package com.example.compassvault.intruder

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IntruderEntry(
    val file: File,
    val timestamp: Long,
    val formattedDate: String
)

/**
 * IntruderCapture quietly takes a photo using the front camera
 * when unauthorized attempts exceed the allowed threshold.
 */
class IntruderCapture(private val context: Context) {

    private val intruderDir = File(context.filesDir, "intruders").apply { mkdirs() }

    fun captureIntruderSelfie(lifecycleOwner: LifecycleOwner, onComplete: (Boolean) -> Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()

                val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, imageCapture)

                val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val photoFile = File(intruderDir, "intruder_${timeStamp}.jpg")
                val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

                imageCapture.takePicture(
                    outputOptions,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                            cameraProvider.unbindAll()
                            onComplete(true)
                        }

                        override fun onError(exc: ImageCaptureException) {
                            cameraProvider.unbindAll()
                            onComplete(false)
                        }
                    }
                )
            } catch (e: Exception) {
                onComplete(false)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun getIntruderLogs(): List<IntruderEntry> {
        val files = intruderDir.listFiles() ?: return emptyList()
        val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
        return files.filter { it.extension.lowercase() == "jpg" }
            .map { file ->
                IntruderEntry(
                    file = file,
                    timestamp = file.lastModified(),
                    formattedDate = dateFormat.format(Date(file.lastModified()))
                )
            }
            .sortedByDescending { it.timestamp }
    }

    fun deleteIntruderEntry(entry: IntruderEntry) {
        if (entry.file.exists()) {
            entry.file.delete()
        }
    }
}
