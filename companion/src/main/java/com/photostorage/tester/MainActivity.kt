package com.photostorage.tester

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.photostorage.tester.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: InjectionViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[InjectionViewModel::class.java]
    }

    private val poolAdapter = PoolAdapter { key, checked ->
        viewModel.toggleSelection(key)
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val denied = results.filterValues { !it }.keys
        if (denied.isNotEmpty()) {
            Toast.makeText(
                this,
                "Media permissions are required to manage injected test media",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val completionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != InjectionService.ACTION_INJECTION_COMPLETE) return
            val tag = intent.getStringExtra("tag")
            val path = intent.getStringExtra("reportPath")
            val success = intent.getBooleanExtra("success", false)
            val error = intent.getStringExtra("error")
            val message = buildString {
                append("Injection complete tag=$tag success=$success")
                path?.let { append("\nreport=$it") }
                error?.let { append("\nerror=$it") }
            }
            viewModel.appendStatus(message)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (handleServiceIntent(intent)) {
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ensurePermissions()
        setupSpinner()
        setupRecyclerView()
        setupButtons()
        collectFlows()
        loadCachedPool()
    }

    private fun loadCachedPool() {
        val config = InjectionConfig(
            tag = "",
            count = 0,
            type = InjectionConfig.Type.BOTH,
            unique = true,
            refBucket = InjectionService.DEFAULT_REF_BUCKET,
            prefix = binding.prefixInput.text?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            seed = null,
            b2KeyId = InjectionService.DEFAULT_KEY_ID,
            b2AppKey = InjectionService.DEFAULT_APP_KEY,
            b2Region = InjectionService.DEFAULT_REGION
        )
        viewModel.refreshPool(config)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (handleServiceIntent(intent)) {
            finish()
        }
    }

    private fun handleServiceIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        if (action !in setOf(
                InjectionService.ACTION_INJECT_PHOTOS,
                InjectionService.ACTION_DELETE_BY_TAG,
                InjectionService.ACTION_WIPE_ALL_TEST_MEDIA,
                InjectionService.ACTION_REPORT_INJECTED
            )
        ) {
            return false
        }

        val serviceIntent = Intent(intent).setClass(this, InjectionService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)
        return true
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(InjectionService.ACTION_INJECTION_COMPLETE)
        ContextCompat.registerReceiver(
            this,
            completionReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(completionReceiver)
    }

    private fun ensurePermissions() {
        val permissions = listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.POST_NOTIFICATIONS
        )
        val needed = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            requestPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun setupSpinner() {
        val types = listOf("both", "photo", "video")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, types)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.typeSpinner.adapter = adapter
    }

    private fun setupRecyclerView() {
        binding.poolRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.poolRecyclerView.adapter = poolAdapter
    }

    private fun setupButtons() {
        binding.injectButton.setOnClickListener { onInjectClicked() }
        binding.deleteByTagButton.setOnClickListener { onDeleteByTagClicked() }
        binding.wipeAllButton.setOnClickListener { onWipeAllClicked() }
        binding.clearCacheButton.setOnClickListener { viewModel.clearCache() }
        binding.refreshPoolButton.setOnClickListener { onRefreshPoolClicked() }
    }

    private fun collectFlows() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.poolAssets.collect { poolAdapter.submitList(it) }
                }
                launch {
                    viewModel.isWorking.collect { working ->
                        binding.progressBar.visibility = if (working) View.VISIBLE else View.GONE
                        setFormEnabled(!working)
                    }
                }
                launch {
                    viewModel.statusLog.collect { binding.statusLog.text = it }
                }
            }
        }
    }

    private fun onInjectClicked() {
        val tag = binding.tagInput.text?.toString()?.trim().takeIf { it?.isNotEmpty() == true }
            ?: generateTag()
        binding.tagInput.setText(tag)

        val count = binding.countInput.text?.toString()?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val typeString = binding.typeSpinner.selectedItem?.toString() ?: "both"
        val type = when (typeString.lowercase()) {
            "photo" -> InjectionConfig.Type.PHOTO
            "video" -> InjectionConfig.Type.VIDEO
            else -> InjectionConfig.Type.BOTH
        }
        val prefix = binding.prefixInput.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val seed = binding.seedInput.text?.toString()?.toIntOrNull()

        val config = InjectionConfig(
            tag = tag,
            count = count,
            type = type,
            unique = true,
            refBucket = InjectionService.DEFAULT_REF_BUCKET,
            prefix = prefix,
            seed = seed,
            b2KeyId = InjectionService.DEFAULT_KEY_ID,
            b2AppKey = InjectionService.DEFAULT_APP_KEY,
            b2Region = InjectionService.DEFAULT_REGION
        )
        viewModel.inject(config)
    }

    private fun onDeleteByTagClicked() {
        val tag = binding.tagInput.text?.toString()?.trim()
        if (tag.isNullOrEmpty()) {
            Toast.makeText(this, "Enter a tag", Toast.LENGTH_SHORT).show()
            return
        }
        viewModel.deleteByTag(tag)
    }

    private fun onWipeAllClicked() {
        viewModel.wipeAllTestMedia()
    }

    private fun onRefreshPoolClicked() {
        val prefix = binding.prefixInput.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val config = InjectionConfig(
            tag = "",
            count = 0,
            type = InjectionConfig.Type.BOTH,
            unique = true,
            refBucket = InjectionService.DEFAULT_REF_BUCKET,
            prefix = prefix,
            seed = null,
            b2KeyId = InjectionService.DEFAULT_KEY_ID,
            b2AppKey = InjectionService.DEFAULT_APP_KEY,
            b2Region = InjectionService.DEFAULT_REGION
        )
        viewModel.refreshFromCloud(config)
    }

    private fun setFormEnabled(enabled: Boolean) {
        binding.tagInput.isEnabled = enabled
        binding.countInput.isEnabled = enabled
        binding.typeSpinner.isEnabled = enabled
        binding.prefixInput.isEnabled = enabled
        binding.seedInput.isEnabled = enabled
        binding.injectButton.isEnabled = enabled
        binding.deleteByTagButton.isEnabled = enabled
        binding.wipeAllButton.isEnabled = enabled
        binding.clearCacheButton.isEnabled = enabled
        binding.refreshPoolButton.isEnabled = enabled
    }

    private fun generateTag(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return (1..6)
            .map { chars.random() }
            .joinToString("")
    }
}
