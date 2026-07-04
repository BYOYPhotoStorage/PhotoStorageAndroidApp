package com.photostorage.tester

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.photostorage.tester.databinding.ItemPoolAssetBinding

class PoolAdapter(
    private val onCheckedChanged: (String, Boolean) -> Unit
) : ListAdapter<RefAsset, PoolAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ItemPoolAssetBinding.inflate(inflater, parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(
        private val binding: ItemPoolAssetBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(asset: RefAsset) {
            binding.nameText.text = asset.filename
            val kindLabel = when (asset.kind) {
                RefAsset.Kind.PHOTO -> "Photo"
                RefAsset.Kind.VIDEO -> "Video"
                RefAsset.Kind.UNKNOWN -> "Unknown"
            }
            val sizeMb = asset.sizeBytes / (1024.0 * 1024.0)
            binding.metaText.text = String.format(
                java.util.Locale.US,
                "%s · %.2f MB",
                kindLabel,
                sizeMb
            )
            binding.checkBox.setOnCheckedChangeListener(null)
            binding.checkBox.isChecked = false
            binding.checkBox.setOnCheckedChangeListener { _, isChecked ->
                onCheckedChanged(asset.key, isChecked)
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<RefAsset>() {
            override fun areItemsTheSame(oldItem: RefAsset, newItem: RefAsset): Boolean {
                return oldItem.key == newItem.key
            }

            override fun areContentsTheSame(oldItem: RefAsset, newItem: RefAsset): Boolean {
                return oldItem == newItem
            }
        }
    }
}
