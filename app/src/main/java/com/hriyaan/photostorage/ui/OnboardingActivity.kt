package com.hriyaan.photostorage.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import aws.sdk.kotlin.services.s3.model.NoSuchBucket
import aws.sdk.kotlin.services.s3.model.S3Exception
import com.hriyaan.photostorage.MainActivity
import com.hriyaan.photostorage.PhotoBackupApp
import com.hriyaan.photostorage.R
import com.hriyaan.photostorage.b2.S3ClientFactory
import com.hriyaan.photostorage.b2.S3Config
import com.hriyaan.photostorage.b2.S3Uploader
import com.hriyaan.photostorage.data.B2Credentials
import com.hriyaan.photostorage.data.PrefsStore
import com.hriyaan.photostorage.databinding.ActivityOnboardingBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding

    private val prefsStore: PrefsStore by lazy {
        (application as PhotoBackupApp).prefsStore
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.connectButton.setOnClickListener { onConnect() }
        binding.loginDefaultsButton.setOnClickListener { loginWithDefaults() }
        binding.loginTest0307Button.setOnClickListener { loginWithTest0307() }
    }

    private fun loginWithDefaults() {
        fillCredentials(DEFAULT_BUCKET_NAME)
        onConnect()
    }

    private fun loginWithTest0307() {
        fillCredentials(TEST0307_BUCKET_NAME)
        onConnect()
    }

    private fun fillCredentials(bucketName: String) {
        binding.keyIdInput.setText(DEFAULT_KEY_ID)
        binding.appKeyInput.setText(DEFAULT_APP_KEY)
        binding.bucketInput.setText(bucketName)
    }

    private fun onConnect() {
        val keyId = binding.keyIdInput.text?.toString()?.trim().orEmpty()
        val appKey = binding.appKeyInput.text?.toString()?.trim().orEmpty()
        val bucket = binding.bucketInput.text?.toString()?.trim().orEmpty()

        if (keyId.isEmpty() || appKey.isEmpty() || bucket.isEmpty()) {
            showError(getString(R.string.error_blank_fields))
            return
        }

        binding.connectButton.isEnabled = false
        binding.progressBar.isVisible = true
        binding.errorText.isVisible = false

        val creds = B2Credentials(keyId, appKey, bucket)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val client = S3ClientFactory.create(creds, S3Config.forBucket(bucket))
                val uploader = S3Uploader(client, bucket)
                try {
                    uploader.validateCredentials()
                } finally {
                    uploader.close()
                }
            }
            result.onSuccess {
                prefsStore.saveCredentials(creds)
                (application as PhotoBackupApp).initializeCloudServices()
                startActivity(Intent(this@OnboardingActivity, MainActivity::class.java))
                finish()
            }.onFailure { e ->
                showError(messageFor(e))
                binding.connectButton.isEnabled = true
                binding.progressBar.isVisible = false
            }
        }
    }

    private fun showError(text: String) {
        binding.errorText.text = text
        binding.errorText.isVisible = true
    }

    private fun messageFor(e: Throwable): String {
        if (e is NoSuchBucket) return getString(R.string.error_bucket_not_found)
        if (e is S3Exception) {
            when (e.sdkErrorMetadata.errorCode) {
                "InvalidAccessKeyId" -> return getString(R.string.error_invalid_key_id)
                "SignatureDoesNotMatch" -> return getString(R.string.error_invalid_app_key)
                "NoSuchBucket" -> return getString(R.string.error_bucket_not_found)
            }
            return getString(R.string.error_generic_format, e.javaClass.simpleName)
        }
        if (e is IOException) return getString(R.string.error_network)
        return getString(R.string.error_generic_format, e.javaClass.simpleName)
    }

    companion object {
        const val EXTRA_FORCE_RECREDENTIAL = "force_recredential"

        private const val DEFAULT_KEY_ID = "0046d07a497f39b0000000002"
        private const val DEFAULT_APP_KEY = "K004BFJ3Cm8WO/Jbij9ow8dF39Y6I5M"
        private const val DEFAULT_BUCKET_NAME = "keviniti-backup-test"

        // Bucket ID: 06adb097da8429879ff3091b
        private const val TEST0307_BUCKET_NAME = "test0307"
    }
}
