package com.hriyaan.photostorage.ui

import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.ImageLoader
import coil.request.ImageRequest
import com.hriyaan.photostorage.R
import com.hriyaan.photostorage.cache.CloudAssetCacheManager
import com.hriyaan.photostorage.data.UploadDao
import com.hriyaan.photostorage.databinding.ItemDetailPageBinding
import com.hriyaan.photostorage.gallery.GalleryItem
import com.hriyaan.photostorage.gallery.ThumbnailSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DetailAdapter(
    private val imageLoader: ImageLoader,
    private val scope: CoroutineScope,
    private val cacheManager: CloudAssetCacheManager,
    private val canDownload: () -> Boolean
) : ListAdapter<GalleryItem, DetailAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemDetailPageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: VH) {
        holder.release()
        super.onViewRecycled(holder)
    }

    inner class VH(private val binding: ItemDetailPageBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private var mediaController: MediaController? = null
        private var currentItem: GalleryItem? = null
        private var downloadJob: Job? = null

        init {
            binding.videoView.setOnCompletionListener {
                resetVideoState()
            }
            binding.videoView.setOnErrorListener { _, _, _ ->
                Toast.makeText(binding.root.context, R.string.video_playback_error, Toast.LENGTH_SHORT).show()
                resetVideoState()
                true
            }
        }

        fun bind(item: GalleryItem) {
            currentItem = item
            release()
            binding.photoView.reset()

            val context = binding.root.context
            val isVideo = isVideo(item)

            val data: Any = when (item) {
                is GalleryItem.LocalOnly -> item.mediaStoreUri
                is GalleryItem.Synced -> item.mediaStoreUri
                is GalleryItem.CloudOnly -> item.thumbnailSource
            }

            val request = ImageRequest.Builder(context)
                .data(data)
                .placeholder(R.drawable.thumbnail_placeholder)
                .error(R.drawable.thumbnail_error)
                .target(binding.photoView)
                .build()
            imageLoader.enqueue(request)

            binding.photoView.isVisible = true
            binding.videoView.isVisible = false
            binding.videoPlayButton.isVisible = isVideo
            binding.downloadIndeterminate.isVisible = false
            binding.downloadProgressBar.isVisible = false
            binding.downloadProgressBar.progress = 0

            binding.videoPlayButton.setOnClickListener(
                if (isVideo) {
                    { currentItem?.let { onPlayClicked(it) } }
                } else {
                    null
                }
            )

            if (item is GalleryItem.CloudOnly && !isVideo) {
                downloadCloudPhoto(item)
            }
        }

        private fun startVideo(uri: Uri) {
            binding.videoPlayButton.isVisible = false
            binding.photoView.isVisible = false
            binding.videoView.isVisible = true

            val ctx = binding.root.context
            mediaController = MediaController(ctx).apply {
                setAnchorView(binding.videoView)
            }
            binding.videoView.setMediaController(mediaController)
            binding.videoView.setOnPreparedListener {
                binding.videoView.start()
                mediaController?.show(0)
            }
            binding.videoView.requestFocus()
            binding.videoView.setVideoURI(uri)
        }

        private fun resetVideoState() {
            binding.videoView.stopPlayback()
            binding.videoView.setMediaController(null)
            mediaController = null
            binding.videoView.isVisible = false
            binding.photoView.isVisible = true
            binding.downloadIndeterminate.isVisible = false
            binding.downloadProgressBar.isVisible = false
            binding.downloadProgressBar.progress = 0
            val isVideo = currentItem?.let { isVideo(it) } ?: false
            binding.videoPlayButton.isVisible = isVideo
            binding.photoView.reset()
        }

        fun release() {
            downloadJob?.cancel()
            downloadJob = null
            binding.videoView.stopPlayback()
            binding.videoView.setMediaController(null)
            mediaController = null
            binding.photoView.reset()
        }

        private fun onPlayClicked(item: GalleryItem) {
            when (item) {
                is GalleryItem.LocalOnly -> startVideo(item.mediaStoreUri)
                is GalleryItem.Synced -> startVideo(item.mediaStoreUri)
                is GalleryItem.CloudOnly -> playCloudVideo(item)
            }
        }

        private fun playCloudVideo(item: GalleryItem.CloudOnly) {
            val context = binding.root.context
            val s3Key = item.uploadRecord.photoB2Path
            if (s3Key == null) {
                Toast.makeText(context, R.string.video_cloud_playback, Toast.LENGTH_SHORT).show()
                return
            }

            downloadJob?.cancel()
            downloadJob = scope.launch {
                val cached = cacheManager.getCachedFile(s3Key)
                if (cached != null) {
                    startVideo(Uri.fromFile(cached))
                    return@launch
                }

                if (!canDownload()) {
                    Toast.makeText(context, R.string.video_download_wifi_only, Toast.LENGTH_SHORT).show()
                    return@launch
                }

                binding.videoPlayButton.isVisible = false
                binding.downloadIndeterminate.isVisible = true
                binding.downloadProgressBar.isVisible = false

                val result = cacheManager.downloadVideo(
                    s3Key = s3Key,
                    filename = item.filename,
                    onProgress = { bytesRead, totalBytes ->
                        if (!isActive) return@downloadVideo
                        scope.launch(Dispatchers.Main) {
                            if (totalBytes > 0) {
                                binding.downloadIndeterminate.isVisible = false
                                binding.downloadProgressBar.isVisible = true
                                binding.downloadProgressBar.progress = (bytesRead * 100 / totalBytes).toInt()
                            }
                        }
                    }
                )

                if (!isActive) return@launch

                result.fold(
                    onSuccess = { file -> startVideo(Uri.fromFile(file)) },
                    onFailure = {
                        Toast.makeText(context, R.string.video_cloud_playback, Toast.LENGTH_SHORT).show()
                        resetVideoState()
                    }
                )
            }
        }

        private fun downloadCloudPhoto(item: GalleryItem.CloudOnly) {
            val context = binding.root.context
            val s3Key = item.uploadRecord.photoB2Path
            if (s3Key == null) {
                Toast.makeText(context, R.string.photo_cloud_download, Toast.LENGTH_SHORT).show()
                return
            }

            downloadJob?.cancel()
            downloadJob = scope.launch {
                val cached = cacheManager.getCachedFile(s3Key)
                if (cached != null) {
                    loadPhoto(Uri.fromFile(cached))
                    return@launch
                }

                if (!canDownload()) {
                    Toast.makeText(context, R.string.photo_download_wifi_only, Toast.LENGTH_SHORT).show()
                    return@launch
                }

                binding.videoPlayButton.isVisible = false
                binding.downloadIndeterminate.isVisible = true
                binding.downloadProgressBar.isVisible = false

                val result = cacheManager.downloadPhoto(
                    s3Key = s3Key,
                    filename = item.filename,
                    onProgress = { bytesRead, totalBytes ->
                        if (!isActive) return@downloadPhoto
                        scope.launch(Dispatchers.Main) {
                            if (totalBytes > 0) {
                                binding.downloadIndeterminate.isVisible = false
                                binding.downloadProgressBar.isVisible = true
                                binding.downloadProgressBar.progress = (bytesRead * 100 / totalBytes).toInt()
                            }
                        }
                    }
                )

                if (!isActive) return@launch

                result.fold(
                    onSuccess = { file -> loadPhoto(Uri.fromFile(file)) },
                    onFailure = {
                        Toast.makeText(context, R.string.photo_cloud_download, Toast.LENGTH_SHORT).show()
                        resetPhotoDownloadState()
                    }
                )
            }
        }

        private fun loadPhoto(uri: Uri) {
            val context = binding.root.context
            val request = ImageRequest.Builder(context)
                .data(uri)
                .placeholder(R.drawable.thumbnail_placeholder)
                .error(R.drawable.thumbnail_error)
                .target(binding.photoView)
                .build()
            imageLoader.enqueue(request)
            binding.downloadIndeterminate.isVisible = false
            binding.downloadProgressBar.isVisible = false
            binding.downloadProgressBar.progress = 0
        }

        private fun resetPhotoDownloadState() {
            binding.downloadIndeterminate.isVisible = false
            binding.downloadProgressBar.isVisible = false
            binding.downloadProgressBar.progress = 0
        }

        private fun isVideo(item: GalleryItem): Boolean = when (item) {
            is GalleryItem.LocalOnly -> {
                item.queuedRecord?.mediaType == UploadDao.MEDIA_TYPE_VIDEO ||
                    item.filename.endsWith(".mp4", ignoreCase = true) ||
                    item.filename.endsWith(".mov", ignoreCase = true) ||
                    item.filename.endsWith(".webm", ignoreCase = true) ||
                    item.filename.endsWith(".3gp", ignoreCase = true)
            }
            is GalleryItem.Synced -> {
                item.uploadRecord.mediaType == UploadDao.MEDIA_TYPE_VIDEO ||
                    item.filename.endsWith(".mp4", ignoreCase = true) ||
                    item.filename.endsWith(".mov", ignoreCase = true) ||
                    item.filename.endsWith(".webm", ignoreCase = true) ||
                    item.filename.endsWith(".3gp", ignoreCase = true)
            }
            is GalleryItem.CloudOnly -> {
                item.uploadRecord.mediaType == UploadDao.MEDIA_TYPE_VIDEO ||
                    item.filename.endsWith(".mp4", ignoreCase = true) ||
                    item.filename.endsWith(".mov", ignoreCase = true) ||
                    item.filename.endsWith(".webm", ignoreCase = true) ||
                    item.filename.endsWith(".3gp", ignoreCase = true)
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<GalleryItem>() {
            override fun areItemsTheSame(oldItem: GalleryItem, newItem: GalleryItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: GalleryItem, newItem: GalleryItem): Boolean =
                oldItem == newItem
        }
    }
}
