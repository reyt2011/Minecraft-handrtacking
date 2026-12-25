package com.reyt.minecrafttracking

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.lifecycle.ProcessCameraProvider
import java.util.Locale

data class CameraChoice(
    val logicalId: String,
    val physicalId: String? = null,
    val hiddenCamera2Id: String? = null,
    val label: String,
    val isAuto: Boolean = false
) {
    val stableKey: String
        get() = if (isAuto) "auto" else "$logicalId|${physicalId.orEmpty()}|${hiddenCamera2Id.orEmpty()}"
}

/** Camera discovery mirrors the VRBoxCamera picker. */
object CameraSelection {
    private const val PREFS = "minecraft_hand_tracking"
    private const val KEY_LOGICAL = "camera_logical_id"
    private const val KEY_PHYSICAL = "camera_physical_id"
    private const val KEY_HIDDEN = "camera_hidden_id"

    fun saved(context: Context): CameraChoice? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val logical = p.getString(KEY_LOGICAL, null) ?: return null
        return CameraChoice(logical, p.getString(KEY_PHYSICAL, null),
            p.getString(KEY_HIDDEN, null), "Сохранённая камера $logical")
    }

    fun save(context: Context, choice: CameraChoice?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (choice == null || choice.isAuto) {
                remove(KEY_LOGICAL); remove(KEY_PHYSICAL); remove(KEY_HIDDEN)
            } else {
                putString(KEY_LOGICAL, choice.logicalId)
                putString(KEY_PHYSICAL, choice.physicalId)
                putString(KEY_HIDDEN, choice.hiddenCamera2Id)
            }
        }.apply()
    }

    fun discover(context: Context, provider: ProcessCameraProvider): List<CameraChoice> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraXIds = provider.availableCameraInfos.mapNotNull {
            try { Camera2CameraInfo.from(it).cameraId } catch (_: Exception) { null }
        }.toSet()
        val found = mutableListOf<CameraChoice>()
        for (id in manager.cameraIdList) {
            if (id !in cameraXIds) continue
            val c = try { manager.getCameraCharacteristics(id) } catch (_: Exception) { continue }
            val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_FRONT -> "Передняя"
                CameraCharacteristics.LENS_FACING_BACK -> "Задняя"
                else -> "Другая"
            }
            val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.joinToString { String.format(Locale.US, "%.2f мм", it) } ?: "фокус неизвестен"
            found += CameraChoice(id, label = "$facing • камера $id • $focal")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                for (physicalId in c.physicalCameraIds) {
                    val pc = try { manager.getCameraCharacteristics(physicalId) } catch (_: Exception) { continue }
                    val pf = pc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.joinToString { String.format(Locale.US, "%.2f мм", it) } ?: "фокус неизвестен"
                    found += CameraChoice(id, physicalId, label = "↳ Объектив $physicalId • $pf")
                }
            }
        }

        // Match VRBoxCamera's vendor-camera probe; these IDs need direct Camera2 preview.
        val listed = manager.cameraIdList.toSet()
        for (n in 0..31) {
            val id = n.toString()
            if (id in listed) continue
            val c = try { manager.getCameraCharacteristics(id) } catch (_: Exception) { continue }
            val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
            val focalText = focal?.let { String.format(Locale.US, "%.2f мм", it) } ?: "фокус неизвестен"
            val hint = when {
                focal != null && focal < 1.8f -> " • КАНДИДАТ: УЛЬТРАШИРИК"
                focal != null && focal < 3.8f -> " • дополнительный объектив"
                else -> ""
            }
            found += CameraChoice(id, hiddenCamera2Id = id, label = "Camera2 ID $id • $focalText$hint")
        }
        return found
    }
}
