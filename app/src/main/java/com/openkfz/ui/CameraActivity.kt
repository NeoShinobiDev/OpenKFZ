package com.openkfz.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.ImageCapture.OutputFileOptions
import androidx.camera.core.ImageCapture.OutputFileResults
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.openkfz.app.files.documentsDir
import com.openkfz.data.Fahrzeug
import com.openkfz.data.OpenKfzDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CameraActivity : ComponentActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var reviewOverlay: FrameLayout
    private lateinit var reviewImage: ImageView
    private lateinit var captureButton: Button
    private lateinit var settingsButton: Button
    private lateinit var formOverlay: FrameLayout
    private lateinit var formKennzeichen: EditText
    private lateinit var formHalter: EditText
    private lateinit var formFin: EditText
    private lateinit var formHersteller: EditText
    private lateinit var formModell: EditText
    private lateinit var formBaujahr: EditText

    private var imageCapture: ImageCapture? = null
    private var pendingCaptureFile: File? = null
    private var flashMode = ImageCapture.FLASH_MODE_OFF

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            startCamera()
        } else {
            Toast.makeText(this, "Kamera-Berechtigung benötigt", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val density = resources.displayMetrics.density
        val dp = { value: Int -> (value * density).toInt() }

        val frame = FrameLayout(this)

        previewView = PreviewView(this)
        frame.addView(previewView)

        settingsButton = Button(this)
        settingsButton.setOnClickListener { toggleFlash() }

        val settingsParams = FrameLayout.LayoutParams(dp(56), dp(56))
        settingsParams.gravity = Gravity.BOTTOM or Gravity.END
        settingsParams.setMargins(0, 0, dp(16), dp(16))

        frame.addView(settingsButton, settingsParams)

        updateFlashButtonAppearance()

        captureButton = Button(this)
        captureButton.text = "●"
        captureButton.textSize = 28f
        captureButton.setTextColor(Color.parseColor("#2196F3"))

        val captureParams = FrameLayout.LayoutParams(dp(72), dp(72))
        captureParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        captureParams.setMargins(0, 0, 0, dp(24))

        captureButton.setOnClickListener { takePhoto() }

        frame.addView(captureButton, captureParams)

        buildReviewOverlay(dp)
        frame.addView(reviewOverlay)
        buildFormOverlay(dp)
        frame.addView(formOverlay)

        setContentView(frame)

        if (hasCameraPermission()) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

    }

    private fun buildReviewOverlay(dp: (Int) -> Int) {

        reviewOverlay = FrameLayout(this)
        reviewOverlay.setBackgroundColor(Color.BLACK)
        reviewOverlay.visibility = android.view.View.GONE

        reviewImage = ImageView(this)
        reviewImage.scaleType = ImageView.ScaleType.FIT_CENTER
        reviewOverlay.addView(
            reviewImage,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val buttonRow = LinearLayout(this)
        buttonRow.orientation = LinearLayout.HORIZONTAL
        buttonRow.gravity = Gravity.CENTER

        val discard = Button(this)
        discard.text = "Verwerfen"
        discard.setTextColor(Color.WHITE)
        discard.setPadding(dp(24), dp(16), dp(24), dp(16))
        val discardBg = GradientDrawable()
        discardBg.setColor(Color.parseColor("#616161"))
        discardBg.cornerRadius = dp(24).toFloat()
        discard.background = discardBg
        discard.setOnClickListener { discardCapture() }

        val discardParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        discardParams.setMargins(0, 0, dp(16), 0)

        val confirm = Button(this)
        confirm.text = "Übernehmen"
        confirm.setTextColor(Color.WHITE)
        confirm.setPadding(dp(24), dp(16), dp(24), dp(16))
        val confirmBg = GradientDrawable()
        confirmBg.setColor(Color.parseColor("#2196F3"))
        confirmBg.cornerRadius = dp(24).toFloat()
        confirm.background = confirmBg
        confirm.setOnClickListener { confirmCapture() }

        buttonRow.addView(discard, discardParams)
        buttonRow.addView(confirm)

        val rowParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        rowParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        rowParams.setMargins(0, 0, 0, dp(32))

        reviewOverlay.addView(buttonRow, rowParams)

    }

    private fun toggleFlash() {

        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }

        imageCapture?.flashMode = flashMode
        updateFlashButtonAppearance()

    }

    private fun updateFlashButtonAppearance() {

        val (label, color) = when (flashMode) {
            ImageCapture.FLASH_MODE_ON -> "⚡+" to Color.parseColor("#FFC107")
            ImageCapture.FLASH_MODE_AUTO -> "⚡A" to Color.parseColor("#2196F3")
            else -> "⚡-" to Color.parseColor("#9E9E9E")
        }

        settingsButton.text = label
        settingsButton.setTextColor(color)

    }

    private fun hasCameraPermission(): Boolean {

        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    }

    private fun startCamera() {

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({

            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val capture = ImageCapture.Builder().setFlashMode(flashMode).build()
            imageCapture = capture

            try {

                cameraProvider.unbindAll()

                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture
                )

            } catch (e: Exception) {

                Toast.makeText(this, "Kamera konnte nicht gestartet werden", Toast.LENGTH_LONG).show()

            }

        }, ContextCompat.getMainExecutor(this))

    }

    private fun takePhoto() {

        val capture = imageCapture ?: return

        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.GERMANY)
        val tempFile = File(cacheDir, "pending_scan_${dateFormat.format(Date())}.jpg")

        val outputOptions = OutputFileOptions.Builder(tempFile).build()

        captureButton.isEnabled = false

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {

                override fun onImageSaved(output: OutputFileResults) {
                    captureButton.isEnabled = true
                    showReview(tempFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    captureButton.isEnabled = true
                    Toast.makeText(this@CameraActivity, "Aufnahme fehlgeschlagen", Toast.LENGTH_LONG).show()
                }

            }
        )

    }

    private fun showReview(file: File) {

        val bitmap = BitmapFactory.decodeFile(file.absolutePath)

        if (bitmap == null) {
            file.delete()
            Toast.makeText(this, "Aufnahme fehlgeschlagen", Toast.LENGTH_LONG).show()
            return
        }

        pendingCaptureFile = file
        reviewImage.setImageBitmap(bitmap)

        reviewOverlay.visibility = android.view.View.VISIBLE
        captureButton.visibility = android.view.View.GONE
        settingsButton.visibility = android.view.View.GONE

    }

    private fun hideReview() {

        reviewOverlay.visibility = android.view.View.GONE
        captureButton.visibility = android.view.View.VISIBLE
        settingsButton.visibility = android.view.View.VISIBLE

    }

    private fun showForm() {
        reviewOverlay.visibility = android.view.View.GONE
        formOverlay.visibility = android.view.View.VISIBLE
        captureButton.visibility = android.view.View.GONE
        settingsButton.visibility = android.view.View.GONE
    }

    private fun hideForm() {
        formOverlay.visibility = android.view.View.GONE
        captureButton.visibility = android.view.View.VISIBLE
        settingsButton.visibility = android.view.View.VISIBLE
    }

    private fun sanitizeKennzeichen(raw: String): String {
        return raw.trim().uppercase(Locale.GERMANY).replace(Regex("[^A-Z0-9-]"), "")
    }

    private fun discardCapture() {
        pendingCaptureFile?.delete()
        pendingCaptureFile = null
        try {
            formKennzeichen.text.clear()
            formHalter.text.clear()
            formFin.text.clear()
            formHersteller.text.clear()
            formModell.text.clear()
            formBaujahr.text.clear()
        } catch (_: Exception) {}
        hideForm()
        hideReview()
    }

    private fun confirmCapture() {
        val temp = pendingCaptureFile ?: return
        showForm()
    }

    private fun buildFormOverlay(dp: (Int) -> Int) {
        formOverlay = FrameLayout(this)
        formOverlay.setBackgroundColor(Color.parseColor("#F5F5F5"))
        formOverlay.visibility = android.view.View.GONE

        val scroll = ScrollView(this)
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(16), dp(24), dp(16), dp(24))

        fun addLabel(text: String) {
            val tv = TextView(this)
            tv.text = text
            tv.setTextColor(Color.parseColor("#333333"))
            tv.textSize = 14f
            content.addView(tv)
        }

        fun addField(edit: EditText) {
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.setMargins(0, dp(4), 0, dp(12))
            content.addView(edit, params)
        }

        val title = TextView(this)
        title.text = "Fahrzeug erfassen"
        title.textSize = 20f
        title.setTextColor(Color.BLACK)
        title.setPadding(0, 0, 0, dp(12))
        content.addView(title)

        addLabel("Kennzeichen *")
        formKennzeichen = EditText(this)
        formKennzeichen.hint = "z.B. LB-AB 123"
        addField(formKennzeichen)

        addLabel("Halter *")
        formHalter = EditText(this)
        formHalter.hint = "Name des Halters"
        addField(formHalter)

        addLabel("FIN (optional)")
        formFin = EditText(this)
        addField(formFin)

        addLabel("Hersteller (optional)")
        formHersteller = EditText(this)
        addField(formHersteller)

        addLabel("Modell (optional)")
        formModell = EditText(this)
        addField(formModell)

        addLabel("Baujahr (optional)")
        formBaujahr = EditText(this)
        formBaujahr.hint = "z.B. 2020"
        addField(formBaujahr)

        val btnRow = LinearLayout(this)
        btnRow.orientation = LinearLayout.HORIZONTAL
        btnRow.gravity = Gravity.END

        val cancelBtn = Button(this)
        cancelBtn.text = "Abbrechen"
        cancelBtn.setOnClickListener {
            pendingCaptureFile?.delete()
            pendingCaptureFile = null
            try {
                formKennzeichen.text.clear()
                formHalter.text.clear()
                formFin.text.clear()
                formHersteller.text.clear()
                formModell.text.clear()
                formBaujahr.text.clear()
            } catch (_: Exception) {}
            hideForm()
        }
        btnRow.addView(cancelBtn)

        val saveBtn = Button(this)
        saveBtn.text = "Speichern"
        saveBtn.setOnClickListener { saveFromForm() }
        val saveParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        saveParams.setMargins(dp(12), 0, 0, 0)
        btnRow.addView(saveBtn, saveParams)

        val rowParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        rowParams.setMargins(0, dp(8), 0, 0)
        content.addView(btnRow, rowParams)

        scroll.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        formOverlay.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun saveFromForm() {
        val temp = pendingCaptureFile
        if (temp == null || !temp.exists()) {
            Toast.makeText(this, "Kein Foto vorhanden.", Toast.LENGTH_LONG).show()
            hideForm()
            hideReview()
            return
        }

        val kennzeichenRaw = formKennzeichen.text.toString()
        val halterRaw = formHalter.text.toString()
        val finRaw = formFin.text.toString().trim()
        val herstellerRaw = formHersteller.text.toString().trim()
        val modellRaw = formModell.text.toString().trim()
        val baujahrRaw = formBaujahr.text.toString().trim()

        val kennzeichen = sanitizeKennzeichen(kennzeichenRaw)
        if (kennzeichen.isBlank()) {
            Toast.makeText(this, "Kennzeichen ist Pflicht.", Toast.LENGTH_LONG).show()
            return
        }
        if (halterRaw.trim().isBlank()) {
            Toast.makeText(this, "Halter ist Pflicht.", Toast.LENGTH_LONG).show()
            return
        }

        val baujahr = if (baujahrRaw.isBlank()) 0 else baujahrRaw.toIntOrNull() ?: 0

        val safeKz = if (kennzeichen.isBlank()) "OHNE" else kennzeichen
        val targetDir = File(documentsDir(this), safeKz)
        if (!targetDir.exists()) targetDir.mkdirs()

        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.GERMANY)
        val destFile = File(targetDir, "scan_${dateFormat.format(Date())}.jpg")

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    temp.copyTo(destFile, overwrite = true)
                    temp.delete()
                    val fahrzeug = Fahrzeug(
                        halter = halterRaw.trim(),
                        kennzeichen = safeKz,
                        fin = finRaw,
                        hersteller = herstellerRaw,
                        modell = modellRaw,
                        baujahr = baujahr,
                        dokumentpfad = destFile.absolutePath
                    )
                    OpenKfzDatabase.getInstance(this@CameraActivity).fahrzeugDao().insert(fahrzeug)
                }
                Toast.makeText(this@CameraActivity, "Gespeichert: ${destFile.name}", Toast.LENGTH_LONG).show()
                pendingCaptureFile = null
                try {
                    formKennzeichen.text.clear()
                    formHalter.text.clear()
                    formFin.text.clear()
                    formHersteller.text.clear()
                    formModell.text.clear()
                    formBaujahr.text.clear()
                } catch (_: Exception) {}
                hideForm()
                hideReview()
            } catch (e: Exception) {
                Toast.makeText(this@CameraActivity, "Fehler beim Speichern: ${e.message ?: "unbekannt"}. Foto bleibt erhalten.", Toast.LENGTH_LONG).show()
            }
        }
    }

}
