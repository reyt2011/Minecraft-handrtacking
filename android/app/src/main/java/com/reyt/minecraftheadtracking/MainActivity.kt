package com.reyt.minecraftheadtracking

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.core.ImageProxy
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var stereo: StereoPreviewView
    private lateinit var status: TextView
    private lateinit var cameraButton: Button
    private lateinit var cameraRotationButton: Button
    private lateinit var handRotationButton: Button
    private var provider: ProcessCameraProvider? = null
    private var selectedLogicalId: String? = null
    private var selectedPhysicalId: String? = null
    private var selectedLensFacing = CameraSelector.LENS_FACING_BACK
    private var cameraRotation = 0
    private var handRotation = 0
    private var landmarker: HandLandmarker? = null
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastHandCount = -1

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else status.text = "Нужен доступ к камере"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        initHandLandmarker()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else permission.launch(Manifest.permission.CAMERA)
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        stereo = StereoPreviewView(this)
        root.addView(stereo, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        cameraRotationButton = controlButton("CAM 0°")
        handRotationButton = controlButton("HAND 0°")
        cameraButton = controlButton("CAMERA")
        top.addView(cameraRotationButton)
        top.addView(handRotationButton, LinearLayout.LayoutParams(-2, dp(40)).apply { leftMargin = dp(6) })
        top.addView(cameraButton, LinearLayout.LayoutParams(-2, dp(40)).apply { leftMargin = dp(6) })
        cameraRotationButton.setOnClickListener {
            cameraRotation = (cameraRotation + 90) % 360
            cameraRotationButton.text = "CAM ${cameraRotation}°"
            stereo.setCameraRotation(cameraRotation)
        }
        handRotationButton.setOnClickListener {
            handRotation = (handRotation + 90) % 360
            handRotationButton.text = "HAND ${handRotation}°"
        }
        cameraButton.setOnClickListener { showCameraPicker() }
        root.addView(top, FrameLayout.LayoutParams(-2, dp(56), Gravity.TOP or Gravity.START))
        top.removeView(cameraButton)
        root.addView(cameraButton, FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP or Gravity.END).apply { topMargin = dp(8); rightMargin = dp(8) })

        status = TextView(this).apply {
            text = "Ожидание камеры…"
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply { setColor(0xB8000000.toInt()); cornerRadius = dp(9).toFloat() }
        }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        setContentView(root)
    }

    private fun controlButton(label: String) = Button(this).apply {
        text = label
        textSize = 10f
        isAllCaps = false
        setTextColor(Color.WHITE)
        minHeight = dp(40); minimumHeight = dp(40)
        minWidth = dp(68); minimumWidth = dp(68)
        background = GradientDrawable().apply {
            setColor(0xD91B2738.toInt())
            cornerRadius = dp(9).toFloat()
            setStroke(dp(1), 0xFF79C7FF.toInt())
        }
        stateListAnimator = null
        setPadding(dp(8), 0, dp(8), 0)
    }

    private fun initHandLandmarker() {
        try {
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .build()
            landmarker = HandLandmarker.createFromOptions(this, options)
        } catch (e: Exception) {
            status.text = "MediaPipe не запустился: ${e.message ?: "модель недоступна"}"
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                provider = future.get()
                bindCamera()
            } catch (e: Exception) {
                status.text = "Ошибка камеры: ${e.localizedMessage}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val p = provider ?: return
        val previewBuilder = Preview.Builder()
        if (selectedPhysicalId != null) {
            Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(selectedPhysicalId!!)
        }
        val preview = previewBuilder.build().also { it.setSurfaceProvider(stereo.surfaceProvider) }

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(analysisExecutor) { image -> analyze(image) }

        val selectorBuilder = CameraSelector.Builder().requireLensFacing(selectedLensFacing)
        if (selectedLogicalId != null) {
            selectorBuilder.addCameraFilter { infos ->
                infos.filter { info ->
                    try { Camera2CameraInfo.from(info).cameraId == selectedLogicalId } catch (_: Exception) { false }
                }
            }
        }
        try {
            p.unbindAll()
            p.bindToLifecycle(this, selectorBuilder.build(), preview, analysis)
            status.text = "Камера активна • MediaPipe загружается"
        } catch (e: Exception) {
            status.text = "Не удалось открыть выбранную камеру: ${e.localizedMessage}"
            selectedLogicalId = null; selectedPhysicalId = null
        }
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            val detector = landmarker ?: return
            val bitmap = proxy.toBitmap()
            val mpImage = BitmapImageBuilder(bitmap).build()
            val result = detector.detect(mpImage)
            mpImage.close()
            bitmap.recycle()
            val count = result.landmarks().size
            if (count != lastHandCount) {
                lastHandCount = count
                runOnUiThread { status.text = "MediaPipe • рук: ${count} • поворот трекинга: ${handRotation}°" }
            }
        } catch (_: Exception) {
            // Dropped/unsupported frames are ignored; never synthesize missing hand data.
        } finally {
            proxy.close()
        }
    }

    private fun showCameraPicker() {
        val p = provider ?: return
        val options = mutableListOf<CameraOption>()
        for (info in p.availableCameraInfos) {
            try {
                val id = Camera2CameraInfo.from(info).cameraId
                val characteristics = (getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager)
                    .getCameraCharacteristics(id)
                val facing = when (characteristics.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING)) {
                    android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT -> "Передняя"
                    android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK -> "Задняя"
                    else -> "Камера"
                }
                val focal = characteristics.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.joinToString { String.format(java.util.Locale.US, "%.2f мм", it) } ?: "фокус неизвестен"
                val lensFacing = characteristics.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) ?: CameraSelector.LENS_FACING_BACK
                options.add(CameraOption(id, null, lensFacing, "$facing • ID $id • $focal"))
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    for (physical in characteristics.physicalCameraIds) {
                        val pc = (getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager).getCameraCharacteristics(physical)
                        val pf = pc.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                            ?.joinToString { String.format(java.util.Locale.US, "%.2f мм", it) } ?: "фокус неизвестен"
                        options.add(CameraOption(id, physical, lensFacing, "↳ Объектив $physical • $pf"))
                    }
                }
            } catch (_: Exception) {}
        }
        if (options.isEmpty()) {
            status.text = "Камеры не найдены"
            return
        }
        val labels = options.map { it.label }.toTypedArray()
        val selected = options.indexOfFirst { it.logicalId == selectedLogicalId && it.physicalId == selectedPhysicalId }
        AlertDialog.Builder(this)
            .setTitle("Выбрать камеру / объектив")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                selectedLogicalId = options[which].logicalId
                selectedPhysicalId = options[which].physicalId
                selectedLensFacing = options[which].lensFacing
                dialog.dismiss()
                bindCamera()
            }
            .setNegativeButton("Авто / основная") { dialog, _ ->
                selectedLogicalId = null; selectedPhysicalId = null
                selectedLensFacing = CameraSelector.LENS_FACING_BACK
                dialog.dismiss(); bindCamera()
            }
            .setNeutralButton("Закрыть", null)
            .show()
    }

    private data class CameraOption(val logicalId: String, val physicalId: String?, val lensFacing: Int, val label: String)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        try { provider?.unbindAll() } catch (_: Exception) {}
        try { landmarker?.close() } catch (_: Exception) {}
        analysisExecutor.shutdown()
    }
}
