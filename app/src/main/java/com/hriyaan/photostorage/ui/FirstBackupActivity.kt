package com.hriyaan.photostorage.ui

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hriyaan.photostorage.MainActivity
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.R
import com.hriyaan.photostorage.data.FileLogger
import com.hriyaan.photostorage.data.MediaStoreQuery
import com.hriyaan.photostorage.data.PhotoFolder
import com.hriyaan.photostorage.service.UploadForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class FirstBackupActivity : AppCompatActivity() {

    private enum class Step { ENABLE, SCOPE, FOLDERS, VIDEOS, DONE }
    private enum class ScopeOption { NEW_ONLY, WEEKS_2, WEEKS_4, ALL, CUSTOM }

    private var step: Step = Step.ENABLE
    private var autoUploadChoice: Boolean? = null
    private var scopeChoice: ScopeOption = ScopeOption.NEW_ONLY
    private var customDateMs: Long? = null
    private var videosChoice: Boolean = false
    private var backupAllFolders: Boolean = true
    private var selectedFolderIds: MutableSet<String> = mutableSetOf()
    private var allFolders: List<PhotoFolder> = emptyList()

    private lateinit var titleView: TextView
    private lateinit var bodyView: TextView
    private lateinit var contentSlot: FrameLayout
    private lateinit var btnPrimary: Button
    private lateinit var btnSecondary: Button

    private val photoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        FileLogger.getInstance(this).i(TAG, "photoPermissionLauncher result | granted=$granted")
        if (granted) {
            lifecycleScope.launch {
                allFolders = withContext(Dispatchers.IO) {
                    MediaStoreQuery(this@FirstBackupActivity).queryPhotoFolders()
                }
                selectedFolderIds = allFolders.map { it.bucketId }.toMutableSet()
                FileLogger.getInstance(this@FirstBackupActivity).i(TAG, "folders loaded | count=${allFolders.size}")
                advanceTo(Step.SCOPE)
            }
        } else {
            Toast.makeText(this, R.string.first_backup_photos_permission_denied, Toast.LENGTH_LONG).show()
        }
    }

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        FileLogger.getInstance(this).i(TAG, "videoPermissionLauncher result | granted=$granted videosChoice=$videosChoice isFinishing=$isFinishing")
        if (!granted) {
            videosChoice = false
            Toast.makeText(this, R.string.first_backup_videos_permission_denied, Toast.LENGTH_SHORT).show()
        }
        advanceTo(Step.DONE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FileLogger.getInstance(this).start()
        FileLogger.getInstance(this).i(TAG, "onCreate | savedInstanceState=${savedInstanceState != null}")
        setContentView(R.layout.activity_first_backup)

        titleView = findViewById(R.id.title)
        bodyView = findViewById(R.id.body)
        contentSlot = findViewById(R.id.content_slot)
        btnPrimary = findViewById(R.id.btn_primary)
        btnSecondary = findViewById(R.id.btn_secondary)

        renderStep(step)
    }

    override fun onStart() {
        super.onStart()
        FileLogger.getInstance(this).i(TAG, "onStart | step=$step")
    }

    override fun onStop() {
        FileLogger.getInstance(this).i(TAG, "onStop | step=$step isFinishing=$isFinishing")
        super.onStop()
    }

    override fun onDestroy() {
        FileLogger.getInstance(this).i(TAG, "onDestroy | step=$step isFinishing=$isFinishing")
        super.onDestroy()
    }

    override fun onBackPressed() {
        when (step) {
            Step.ENABLE -> super.onBackPressed()
            Step.SCOPE -> {
                step = Step.ENABLE
                renderStep(Step.ENABLE)
            }
            Step.FOLDERS -> {
                step = Step.SCOPE
                renderStep(Step.SCOPE)
            }
            Step.VIDEOS -> {
                step = Step.FOLDERS
                renderStep(Step.FOLDERS)
            }
            Step.DONE -> {
                step = Step.VIDEOS
                renderStep(Step.VIDEOS)
            }
        }
    }

    private fun renderStep(s: Step) {
        FileLogger.getInstance(this).i(TAG, "renderStep | step=$s")
        contentSlot.removeAllViews()
        when (s) {
            Step.ENABLE -> renderEnable()
            Step.SCOPE -> renderScope()
            Step.FOLDERS -> renderFolders()
            Step.VIDEOS -> renderVideos()
            Step.DONE -> commitAndFinish()
        }
    }

    private fun advanceTo(next: Step) {
        FileLogger.getInstance(this).i(TAG, "advanceTo | next=$next")
        step = next
        renderStep(next)
    }

    private fun renderEnable() {
        titleView.text = getString(R.string.first_backup_enable_title)
        bodyView.text = getString(R.string.first_backup_enable_body)

        btnSecondary.visibility = Button.VISIBLE
        btnSecondary.text = getString(R.string.first_backup_enable_secondary)
        btnSecondary.setOnClickListener {
            autoUploadChoice = false
            advanceTo(Step.DONE)
        }

        btnPrimary.text = getString(R.string.first_backup_enable_primary)
        btnPrimary.setOnClickListener {
            autoUploadChoice = true
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES)
                == PackageManager.PERMISSION_GRANTED
            ) {
                lifecycleScope.launch {
                    if (allFolders.isEmpty()) {
                        allFolders = withContext(Dispatchers.IO) {
                            MediaStoreQuery(this@FirstBackupActivity).queryPhotoFolders()
                        }
                        selectedFolderIds = allFolders.map { it.bucketId }.toMutableSet()
                        FileLogger.getInstance(this@FirstBackupActivity).i(TAG, "folders loaded | count=${allFolders.size}")
                    }
                    advanceTo(Step.SCOPE)
                }
            } else {
                photoPermissionLauncher.launch(Manifest.permission.READ_MEDIA_IMAGES)
            }
        }
    }

    private fun renderScope() {
        titleView.text = getString(R.string.first_backup_scope_title)
        bodyView.text = getString(R.string.first_backup_scope_body)

        btnSecondary.visibility = Button.GONE

        val radioGroup = RadioGroup(this).apply {
            val newOnlyBtn = RadioButton(this@FirstBackupActivity).apply {
                text = getString(R.string.first_backup_scope_new_only)
                id = R.id.radio_new_only
                isChecked = scopeChoice == ScopeOption.NEW_ONLY
            }
            val weeks2Btn = RadioButton(this@FirstBackupActivity).apply {
                text = getString(R.string.first_backup_scope_2_weeks)
                id = R.id.radio_2_weeks
                isChecked = scopeChoice == ScopeOption.WEEKS_2
            }
            val weeks4Btn = RadioButton(this@FirstBackupActivity).apply {
                text = getString(R.string.first_backup_scope_4_weeks)
                id = R.id.radio_4_weeks
                isChecked = scopeChoice == ScopeOption.WEEKS_4
            }
            val allBtn = RadioButton(this@FirstBackupActivity).apply {
                text = getString(R.string.first_backup_scope_all)
                id = R.id.radio_all
                isChecked = scopeChoice == ScopeOption.ALL
            }
            val customBtn = RadioButton(this@FirstBackupActivity).apply {
                text = customDateLabel()
                id = R.id.radio_custom_date
                isChecked = scopeChoice == ScopeOption.CUSTOM
            }
            addView(newOnlyBtn)
            addView(weeks2Btn)
            addView(weeks4Btn)
            addView(allBtn)
            addView(customBtn)

            setOnCheckedChangeListener { _, checkedId ->
                scopeChoice = when (checkedId) {
                    R.id.radio_2_weeks -> ScopeOption.WEEKS_2
                    R.id.radio_4_weeks -> ScopeOption.WEEKS_4
                    R.id.radio_all -> ScopeOption.ALL
                    R.id.radio_custom_date -> ScopeOption.CUSTOM
                    else -> ScopeOption.NEW_ONLY
                }
            }
        }
        contentSlot.addView(radioGroup)

        btnPrimary.text = getString(R.string.first_backup_scope_continue)
        btnPrimary.setOnClickListener {
            if (scopeChoice == ScopeOption.CUSTOM && customDateMs == null) {
                showDatePicker(radioGroup)
            } else {
                advanceTo(Step.FOLDERS)
            }
        }
    }

    private fun customDateLabel(): String {
        val date = customDateMs
        return if (date != null) {
            val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
            getString(R.string.first_backup_scope_custom_format, fmt.format(date))
        } else {
            getString(R.string.first_backup_scope_custom)
        }
    }

    private fun showDatePicker(radioGroup: RadioGroup) {
        val cal = Calendar.getInstance()
        DatePickerDialog(
            this,
            { _, year, month, day ->
                cal.set(year, month, day, 0, 0, 0)
                cal.set(Calendar.MILLISECOND, 0)
                customDateMs = cal.timeInMillis
                val customBtn = radioGroup.findViewById<RadioButton>(R.id.radio_custom_date)
                customBtn?.text = customDateLabel()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun renderFolders() {
        titleView.text = getString(R.string.first_backup_folders_title)
        bodyView.text = getString(R.string.first_backup_folders_body)

        btnSecondary.visibility = Button.GONE

        if (allFolders.isEmpty()) {
            val emptyView = TextView(this).apply {
                text = "No folders found"
                textSize = 15f
            }
            contentSlot.addView(emptyView)
        } else {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }

            val recyclerView = RecyclerView(this).apply {
                layoutManager = LinearLayoutManager(this@FirstBackupActivity)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
                adapter = FolderAdapter(
                    allFolders,
                    selectedFolderIds,
                    backupAllFolders
                )
            }

            val allFoldersSwitch = Switch(this@FirstBackupActivity).apply {
                text = getString(R.string.first_backup_all_folders)
                isChecked = backupAllFolders
                setOnCheckedChangeListener { _, isChecked ->
                    backupAllFolders = isChecked
                    if (isChecked) {
                        selectedFolderIds = allFolders.map { it.bucketId }.toMutableSet()
                    }
                    (recyclerView.adapter as? FolderAdapter)?.setAllFoldersMode(isChecked)
                }
            }
            container.addView(allFoldersSwitch)
            container.addView(recyclerView)
            contentSlot.addView(container)
        }

        btnPrimary.text = getString(R.string.first_backup_folders_continue)
        btnPrimary.setOnClickListener {
            advanceTo(Step.VIDEOS)
        }
    }

    private fun renderVideos() {
        titleView.text = getString(R.string.first_backup_videos_title)
        bodyView.text = getString(R.string.first_backup_videos_body)

        btnSecondary.visibility = Button.GONE

        val switch = Switch(this).apply {
            text = getString(R.string.first_backup_videos_toggle)
            isChecked = false
        }
        contentSlot.addView(switch)

        btnPrimary.text = getString(R.string.first_backup_videos_finish)
        btnPrimary.setOnClickListener {
            videosChoice = switch.isChecked
            FileLogger.getInstance(this).i(TAG, "renderVideos finish clicked | videosChoice=$videosChoice")
            if (videosChoice) {
                videoPermissionLauncher.launch(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                advanceTo(Step.DONE)
            }
        }
    }

    private fun commitAndFinish() {
        val logger = FileLogger.getInstance(this)
        logger.i(TAG, "commitAndFinish start | autoUploadChoice=$autoUploadChoice scopeChoice=$scopeChoice videosChoice=$videosChoice")
        val app = application as PhotoBackupApp
        val prefs = app.prefsStore

        val enabled = autoUploadChoice == true
        val since = when (scopeChoice) {
            ScopeOption.NEW_ONLY -> System.currentTimeMillis()
            ScopeOption.WEEKS_2 -> System.currentTimeMillis() - 14L * 24 * 60 * 60 * 1000
            ScopeOption.WEEKS_4 -> System.currentTimeMillis() - 28L * 24 * 60 * 60 * 1000
            ScopeOption.ALL -> 0L
            ScopeOption.CUSTOM -> customDateMs ?: System.currentTimeMillis()
        }

        prefs.writeFirstBackupCompletion(
            autoUploadEnabled = enabled,
            firstBackupSince = since,
            videosEnabled = videosChoice,
            selectedBucketIds = selectedFolderIds,
            lastScanTimestamp = if (enabled) 0L else null,
            firstBackupFlowCompleted = true
        )
        prefs.setBackupAllFolders(backupAllFolders)
        logger.i(TAG, "commitAndFinish prefs written | enabled=$enabled since=$since videos=$videosChoice buckets=${selectedFolderIds.size} allFolders=$backupAllFolders")

        if (enabled) {
            try {
                UploadForegroundService.start(applicationContext)
                logger.i(TAG, "commitAndFinish UploadForegroundService.start requested")
            } catch (e: Exception) {
                logger.e(TAG, "commitAndFinish failed to start UploadForegroundService", e)
            }
        }

        logger.i(TAG, "commitAndFinish navigating to MainActivity")
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    private class FolderAdapter(
        private val items: List<PhotoFolder>,
        private val selectedIds: MutableSet<String>,
        private var allFoldersMode: Boolean
    ) : RecyclerView.Adapter<FolderAdapter.VH>() {

        fun setAllFoldersMode(enabled: Boolean) {
            if (allFoldersMode == enabled) return
            allFoldersMode = enabled
            if (enabled) {
                selectedIds.addAll(items.map { it.bucketId })
            }
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_folder_selection, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val folder = items[position]
            holder.nameView.text = folder.bucketName
            holder.countView.text = holder.itemView.context.resources
                .getQuantityString(R.plurals.folder_items_count, folder.itemCount, folder.itemCount)
            holder.checkbox.setOnCheckedChangeListener(null)
            holder.checkbox.isChecked = folder.bucketId in selectedIds || allFoldersMode
            holder.checkbox.isEnabled = !allFoldersMode
            holder.checkbox.setOnCheckedChangeListener { _, isChecked ->
                if (allFoldersMode) return@setOnCheckedChangeListener
                if (isChecked) selectedIds.add(folder.bucketId)
                else selectedIds.remove(folder.bucketId)
            }
        }

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val checkbox: CheckBox = itemView.findViewById(R.id.checkbox)
            val nameView: TextView = itemView.findViewById(R.id.folder_name)
            val countView: TextView = itemView.findViewById(R.id.folder_count)
        }
    }

    companion object {
        private const val TAG = "FirstBackupActivity"
    }
}
