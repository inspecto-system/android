package dev.inspecto.android.feature.inspections

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.inspecto.android.R
import dev.inspecto.android.feature.photos.MAX_OBSERVATION_PHOTOS
import dev.inspecto.android.feature.photos.hasCameraPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Starts the system camera writing into a file of the app (shared through the FileProvider) and
 * hands the file over when a photo was taken. Asks for the camera permission first: the app
 * declares it for CameraX, so the system camera may not be started without it.
 */
@Composable
fun rememberShotLauncher(onShot: (File) -> Unit): () -> Unit {
    val context = LocalContext.current
    var shot by remember { mutableStateOf<File?>(null) }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
            val file = shot
            shot = null
            if (taken && file != null && file.length() > 0) onShot(file) else file?.delete()
        }

    fun open() {
        val file = File(File(context.cacheDir, "shots").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        shot = file
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        camera.launch(uri)
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) open()
        }
    return { if (hasCameraPermission(context)) open() else permission.launch(Manifest.permission.CAMERA) }
}

@Composable
fun rememberGalleryLauncher(onPhoto: (Uri) -> Unit): () -> Unit {
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let(onPhoto)
        }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Photo button and the categories suggested for the photo; a tap chooses a category. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DefectPhotoStep(
    state: DefectPhotoState,
    categoryId: UUID?,
    onTakePhoto: () -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    onChoose: (UUID) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val label =
            when {
                state.working -> R.string.defect_photo_working
                state.photos.isNotEmpty() -> R.string.defect_photo_retake
                else -> R.string.defect_photo_take
            }
        val canAddPhoto = !state.working && state.photos.size < MAX_OBSERVATION_PHOTOS
        OutlinedButton(onClick = onTakePhoto, enabled = canAddPhoto) {
            Text(stringResource(label))
        }
        OutlinedButton(onClick = onPickPhoto, enabled = canAddPhoto) {
            Text(stringResource(R.string.defect_photo_pick))
        }
        if (state.failed) Hint(R.string.defect_photo_failed)
        if (state.photos.isNotEmpty()) {
            Text(stringResource(R.string.defect_photo_count, state.photos.size, MAX_OBSERVATION_PHOTOS))
        }
        state.photos.forEachIndexed { index, photo ->
            ShotPreview(photo, index + 1) { onRemovePhoto(photo.photo.id) }
        }
        val photo = state.photo ?: return@Column
        val items = photo.suggestions?.items.orEmpty()
        when {
            photo.photoId == null -> Hint(R.string.defect_suggestions_offline)
            items.isEmpty() -> Hint(R.string.defect_suggestions_none)
            else -> {
                Text(stringResource(R.string.defect_suggestions_hint), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.forEach { item ->
                        FilterChip(
                            selected = item.categoryId == categoryId,
                            onClick = { onChoose(item.categoryId) },
                            label = {
                                val percent = (item.probability.toDouble() * PERCENT).roundToInt()
                                Text(stringResource(R.string.defect_suggestion_item, item.name, percent))
                            },
                        )
                    }
                }
            }
        }
        Hint(R.string.defect_photo_attached)
    }
}

@Composable
private fun ShotPreview(
    photo: DefectPhoto,
    number: Int,
    onRemove: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, photo.photo.id) {
        value =
            withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(
                    photo.photo.file.path,
                    BitmapFactory.Options().apply {
                        inSampleSize =
                            THUMBNAIL_SAMPLE
                    },
                )
            }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(48.dp)) }
        TextButton(onClick = onRemove) { Text(stringResource(R.string.defect_photo_remove, number)) }
    }
}

@Composable
private fun Hint(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodySmall)
}

private const val PERCENT = 100
private const val THUMBNAIL_SAMPLE = 8
