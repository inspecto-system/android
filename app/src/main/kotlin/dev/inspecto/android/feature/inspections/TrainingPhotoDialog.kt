package dev.inspecto.android.feature.inspections

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.inspecto.android.R
import dev.inspecto.android.api.models.ObservationPhoto
import dev.inspecto.android.core.error.AppError
import dev.inspecto.android.core.error.messageRes
import dev.inspecto.android.ui.components.ErrorText
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

private const val PREVIEW_HEIGHT_DP = 160

internal data class TrainingPhoto(
    val observationId: UUID,
    val categoryId: UUID,
    val photo: ObservationPhoto,
)

@HiltViewModel
internal class TrainingPhotoViewModel
    @Inject
    constructor(
        private val defects: DefectRepository,
    ) : ViewModel() {
        suspend fun update(
            selected: TrainingPhoto,
            confirm: Boolean,
        ) = defects.setPhotoTrainingLabel(selected, confirm)
    }

@Composable
internal fun TrainingPhotoDialog(
    selected: TrainingPhoto,
    category: String,
    thumbnail: suspend (UUID) -> Bitmap?,
    onSaved: () -> Unit,
    onClose: () -> Unit,
    viewModel: TrainingPhotoViewModel = hiltViewModel(),
) {
    val scope = rememberCoroutineScope()
    var trainingCategoryId by remember(selected) { mutableStateOf(selected.photo.trainingCategoryId) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val image by produceState<Bitmap?>(null, selected.photo.photoId) { value = thumbnail(selected.photo.photoId) }
    val change: (Boolean) -> Unit = { confirm ->
        saving = true
        error = null
        scope.launch {
            try {
                viewModel.update(selected, confirm)
                trainingCategoryId = selected.categoryId.takeIf { confirm }
                onSaved()
            } catch (e: AppError) {
                error = e.messageRes()
            } finally {
                saving = false
            }
        }
    }
    val confirmed = trainingCategoryId == selected.categoryId
    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text(stringResource(R.string.photo_training_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                image?.let {
                    Image(
                        it.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(PREVIEW_HEIGHT_DP.dp),
                    )
                }
                Text(
                    stringResource(
                        if (confirmed) R.string.photo_training_allowed else R.string.photo_training_explain,
                        category,
                    ),
                )
                ErrorText(error)
            }
        },
        confirmButton = {
            if (!confirmed) {
                TextButton(onClick = { change(true) }, enabled = !saving) {
                    Text(stringResource(R.string.photo_training_confirm))
                }
            }
        },
        dismissButton = {
            if (trainingCategoryId != null) {
                TextButton(onClick = { change(false) }, enabled = !saving) {
                    Text(stringResource(R.string.photo_training_revoke))
                }
            }
            TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(R.string.photo_training_close)) }
        },
    )
}
