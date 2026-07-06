package com.photostorage.tester

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class InjectionViewModel(application: Application) : AndroidViewModel(application) {

    private val _poolAssets = MutableStateFlow<List<RefAsset>>(emptyList())
    val poolAssets: StateFlow<List<RefAsset>> = _poolAssets

    private val _selectedKeys = MutableStateFlow<Set<String>>(emptySet())
    val selectedKeys: StateFlow<Set<String>> = _selectedKeys

    private val _isWorking = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = _isWorking

    private val _statusLog = MutableStateFlow("Ready")
    val statusLog: StateFlow<String> = _statusLog

    private val injector = MediaInjector(application)
    private val cache = RefAssetCache(File(application.filesDir, "refAssetCache"))

    fun refreshPool(config: InjectionConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            _isWorking.value = true
            val cached = cache.load(config.refBucket, config.prefix)
            if (cached != null) {
                _poolAssets.value = cached.filter {
                    it.kind == RefAsset.Kind.PHOTO || it.kind == RefAsset.Kind.VIDEO
                }
                _selectedKeys.value = emptySet()
                appendStatus("Pool loaded from cache: ${cached.size} assets")
                _isWorking.value = false
                return@launch
            }
            fetchAndCachePool(config)
        }
    }

    fun refreshFromCloud(config: InjectionConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            _isWorking.value = true
            cache.clear(config.refBucket, config.prefix)
            appendStatus("Cache cleared, fetching from cloud…")
            fetchAndCachePool(config)
        }
    }

    private suspend fun fetchAndCachePool(config: InjectionConfig) {
        val credentials = B2Credentials(config.b2KeyId, config.b2AppKey, config.refBucket)
        val s3Config = S3Config.forBucket(config.refBucket, config.b2Region)
        val client = S3ClientFactory.create(credentials, s3Config)
        val bucketClient = RefBucketClient(client, config.refBucket)
        try {
            val result = bucketClient.listAssets(config.prefix)
            val assets = result.getOrThrow()
            cache.save(config.refBucket, config.prefix, assets)
            _poolAssets.value = assets.filter {
                it.kind == RefAsset.Kind.PHOTO || it.kind == RefAsset.Kind.VIDEO
            }
            _selectedKeys.value = emptySet()
            appendStatus("Pool listed from cloud: ${assets.size} assets")
        } catch (e: Throwable) {
            appendStatus("Pool list failed: ${e.message}")
        } finally {
            bucketClient.close()
            _isWorking.value = false
        }
    }

    fun toggleSelection(key: String) {
        _selectedKeys.value = _selectedKeys.value.toMutableSet().apply {
            if (contains(key)) remove(key) else add(key)
        }
    }

    fun inject(config: InjectionConfig) {
        val context = getApplication<Application>()
        val intent = Intent(context, InjectionService::class.java).apply {
            action = InjectionService.ACTION_INJECT_PHOTOS
            putExtra("tag", config.tag)
            putExtra("count", config.count)
            putExtra("type", when (config.type) {
                InjectionConfig.Type.PHOTO -> "photo"
                InjectionConfig.Type.VIDEO -> "video"
                InjectionConfig.Type.BOTH -> "both"
            })
            putExtra("unique", config.unique)
            putExtra("refBucket", config.refBucket)
            config.prefix?.let { putExtra("prefix", it) }
            config.seed?.let { putExtra("seed", it) }
            putExtra("b2KeyId", config.b2KeyId)
            putExtra("b2AppKey", config.b2AppKey)
            putExtra("b2Region", config.b2Region)
        }
        ContextCompat.startForegroundService(context, intent)
        appendStatus("Injection service started for tag ${config.tag}")
    }

    fun deleteByTag(tag: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isWorking.value = true
            appendStatus("Deleting by tag $tag…")
            try {
                val count = injector.deleteByTag(tag)
                appendStatus("Deleted $count items")
            } catch (e: Throwable) {
                appendStatus("Delete failed: ${e.message}")
            } finally {
                _isWorking.value = false
            }
        }
    }

    fun wipeAllTestMedia() {
        viewModelScope.launch(Dispatchers.IO) {
            _isWorking.value = true
            appendStatus("Wiping all test media…")
            try {
                val count = injector.wipeAllTestMedia()
                appendStatus("Wiped $count items")
            } catch (e: Throwable) {
                appendStatus("Wipe failed: ${e.message}")
            } finally {
                _isWorking.value = false
            }
        }
    }

    fun clearCache() {
        val deleted = injector.clearCache()
        appendStatus("Cache cleared: $deleted")
    }

    fun appendStatus(message: String) {
        val timestamp = java.text.SimpleDateFormat(
            "HH:mm:ss",
            java.util.Locale.US
        ).format(java.util.Date())
        _statusLog.value = "[$timestamp] $message"
    }
}
