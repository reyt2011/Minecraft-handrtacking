package com.reyt.minecraftheadtracking

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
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
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {
    private lateinit var stereo: StereoPreviewView
    private lateinit var status: TextView
    private lateinit var cameraButton: Button
    private lateinit var cameraRotationButton: Button
    private lateinit var handRotationButton: Button
    private lateinit var pcButton: Button
    private var provider: ProcessCameraProvider? = null
    private var selectedLogicalId: String? = null
    private var selectedPhysicalId: String? = null
    private var selectedLensFacing = CameraSelector.LENS_FACING_BACK
    private var cameraRotation = 0
    private var handRotation = 0
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val sending = AtomicBoolean(false)
    @Volatile private var networkEnabled = false
    @Volatile private var pcHost = ""
    @Volatile private var pcPort = 5010
    private var socket: Socket? = null
    private var output: DataOutputStream? = null
    private var sentFrames = 0
    private var lastRateAt = System.currentTimeMillis()

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else status.text = "Нужен доступ к камере"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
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
        top.addView(cameraRotationButton)
        top.addView(handRotationButton, LinearLayout.LayoutParams(-2, dp(40)).apply { leftMargin = dp(6) })
        cameraRotationButton.setOnClickListener {
            cameraRotation = (cameraRotation + 90) % 360
            cameraRotationButton.text = "CAM ${cameraRotation}°"
            stereo.setCameraRotation(cameraRotation)
        }
        handRotationButton.setOnClickListener {
            handRotation = (handRotation + 90) % 360
            handRotationButton.text = "HAND ${handRotation}°"
        }
        root.addView(top, FrameLayout.LayoutParams(-2, dp(56), Gravity.TOP or Gravity.START))
        cameraButton = controlButton("CAMERA")
        cameraButton.setOnClickListener { showCameraPicker() }
        root.addView(cameraButton, FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP or Gravity.END).apply { topMargin = dp(8); rightMargin = dp(8) })
        pcButton = controlButton("PC: OFF")
        pcButton.setOnClickListener { showPcDialog() }
        root.addView(pcButton, FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP or Gravity.END).apply { topMargin = dp(56); rightMargin = dp(8) })
        status = TextView(this).apply {
            text = "Камера готова • подключи ПК"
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

    private fun showPcDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
        }
        val host = EditText(this).apply {
            hint = "IP компьютера, например 192.168.1.10"
            setSingleLine(true)
            setText(pcHost)
        }
        val port = EditText(this).apply {
            hint = "Порт"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(pcPort.toString())
        }
        panel.addView(host)
        panel.addView(port)
        AlertDialog.Builder(this)
            .setTitle("Передача камеры на ПК")
            .setMessage("Телефон и компьютер должны быть в одной Wi-Fi сети. На ПК сначала запусти receiver.")
            .setView(panel)
            .setPositiveButton("Подключить") { _, _ ->
                val address = host.text.toString().trim()
                val p = port.text.toString().toIntOrNull() ?: 5010
                if (address.isNotBlank() && p in 1..65535) {
                    pcHost = address
                    pcPort = p
                    networkEnabled = true
                    closeSocket()
                    pcButton.text = "PC: ON"
                    status.text = "Подключаюсь к $pcHost:$pcPort…"
                } else status.text = "Проверь IP и порт"
            }
            .setNegativeButton(if (networkEnabled) "Отключить" else "Отмена") { _, _ ->
                networkEnabled = false
                closeSocket()
                pcButton.text = "PC: OFF"
                status.text = "Передача выключена"
            }
            .show()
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
        if (selectedPhysicalId != null) Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(selectedPhysicalId!!)
        val preview = previewBuilder.build().also { it.setSurfaceProvider(stereo.surfaceProvider) }
        val analysis = ImageAnalysis.Builder()
            .setTargetResolution(android.util.Size(640, 480))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysis.setAnalyzer(analysisExecutor) { image -> sendFrame(image) }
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
            status.text = if (networkEnabled) "Камера активна • отправка на ПК…" else "Камера активна • нажми PC"
        } catch (e: Exception) {
            status.text = "Не удалось открыть выбранную камеру: ${e.localizedMessage}"
            selectedLogicalId = null; selectedPhysicalId = null
        }
    }

    private fun sendFrame(proxy: ImageProxy) {
        try {
            if (!networkEnabled || !sending.compareAndSet(false, true)) return
            val bitmap = proxy.toBitmap()
            val rotation = proxy.imageInfo.rotationDegrees
            val upright = if (rotation == 0) bitmap else {
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                bitmap.recycle()
                rotated
            }
            val bytes = java.io.ByteArrayOutputStream().use { stream ->
                upright.compress(Bitmap.CompressFormat.JPEG, 82, stream)
                stream.toByteArray()
            }
            upright.recycle()
            networkExecutor.execute {
                try {
                    ensureSocket()
                    val out = output ?: throw IllegalStateException("Нет соединения")
                    out.writeInt(bytes.size)
                    out.write(bytes)
                    out.flush()
                    sentFrames++
                    val now = System.currentTimeMillis()
                    if (now - lastRateAt >= 1000) {
                        val fps = sentFrames * 1000 / (now - lastRateAt)
                        sentFrames = 0
                        lastRateAt = now
                        runOnUiThread { if (networkEnabled) status.text = "ПК подключён • отправка ${fps} FPS • JPEG 640×480" }
                    }
                } catch (e: Exception) {
                    closeSocket()
                    runOnUiThread { if (networkEnabled) status.text = "Нет связи с ПК: ${e.message ?: "ошибка сети"}" }
                } finally {
                    sending.set(false)
                }
            }
        } catch (_: Exception) {
            sending.set(false)
        } finally {
            proxy.close()
        }
    }

    @Synchronized private fun ensureSocket() {
        if (socket?.isConnected == true && socket?.isClosed == false) return
        closeSocket()
        val s = Socket()
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(pcHost, pcPort), 1200)
        socket = s
        output = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 64 * 1024))
        runOnUiThread { if (networkEnabled) status.text = "ПК подключён • передаю видео…" }
    }

    @Synchronized private fun closeSocket() {
        try { output?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        output = null
        socket = null
    }

    private fun showCameraPicker() {
        val p = provider ?: return
        val options = mutableListOf<CameraOption>()
        for (info in p.availableCameraInfos) {
            try {
                val id = Camera2CameraInfo.from(info).cameraId
                val manager = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val characteristics = manager.getCameraCharacteristics(id)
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
                        val pc = manager.getCameraCharacteristics(physical)
                        val pf = pc.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                            ?.joinToString { String.format(java.util.Locale.US, "%.2f мм", it) } ?: "фокус неизвестен"
                        options.add(CameraOption(id, physical, lensFacing, "↳ Объектив $physical • $pf"))
                    }
                }
            } catch (_: Exception) {}
        }
        if (options.isEmpty()) { status.text = "Камеры не найдены"; return }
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
        networkEnabled = false
        closeSocket()
        try { provider?.unbindAll() } catch (_: Exception) {}
        analysisExecutor.shutdown()
        networkExecutor.shutdown()
    }
}
