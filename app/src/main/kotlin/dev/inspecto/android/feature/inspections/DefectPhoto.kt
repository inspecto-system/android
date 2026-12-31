package dev.inspecto.android.feature.inspections

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.inspecto.android.api.apis.SuggestionsApi
import dev.inspecto.android.api.models.SuggestionItem
import dev.inspecto.android.api.models.SuggestionRequest
import dev.inspecto.android.core.error.AppError
import dev.inspecto.android.core.error.apiCall
import dev.inspecto.android.feature.photos.MAX_OBSERVATION_PHOTOS
import dev.inspecto.android.feature.photos.PhotoRepository
import dev.inspecto.android.feature.photos.PreparedPhoto
import dev.inspecto.android.feature.photos.prepareGalleryPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

/** Categories ml-service suggests for an uploaded photo (T-602); suggestions are optional. */
class SuggestionRepository
    @Inject
    constructor(
        private val api: SuggestionsApi,
    ) {
        /** The answer, or null when there is none (no network, server error). */
        suspend fun suggest(photoId: UUID): Suggestions? =
            try {
                val answer = apiCall { api.suggestCategories(SuggestionRequest(photoId)) }
                Suggestions(answer.suggestionId, answer.items)
            } catch (ignored: AppError) {
                // Suggestions are optional: no answer means no suggestion, never an error.
                null
            }
    }

/**
 * Suggestions shown for a photo.
 *
 * @param suggestionId to send with the new defect; null when there are no suggestions
 */
data class Suggestions(
    val suggestionId: UUID?,
    val items: List<SuggestionItem>,
)

/** The photo taken in the new-defect dialog and what the model suggested for it. */
data class DefectPhoto(
    val photo: PreparedPhoto,
    /** Set when the photo was uploaded at once; otherwise the queue uploads it later. */
    val photoId: UUID? = null,
    val suggestions: Suggestions? = null,
)

data class DefectPhotoState(
    val photos: List<DefectPhoto> = emptyList(),
    val working: Boolean = false,
    val failed: Boolean = false,
) {
    val photo: DefectPhoto? get() = photos.firstOrNull()
}

/**
 * Photo step of a new defect (T-603): the shot is compressed, uploaded at once when there is a
 * network and ml-service is asked for categories. Without a network the photo simply waits in the
 * queue and there are no suggestions.
 */
@HiltViewModel
class DefectPhotoViewModel
    @Inject
    constructor(
        private val photos: PhotoRepository,
        private val suggestions: SuggestionRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(DefectPhotoState())
        val state: StateFlow<DefectPhotoState> = mutableState.asStateFlow()
        private var taking: Job? = null

        /** Adds a shot, asking for category suggestions on the first photo. */
        fun taken(
            shot: File,
            propertyId: UUID,
        ) {
            if (!add(propertyId) { photos.prepare(shot) }) shot.delete()
        }

        fun picked(
            context: Context,
            uri: Uri,
            propertyId: UUID,
        ) {
            add(propertyId) { prepareGalleryPhoto(context, uri, photos::prepare) }
        }

        private fun add(
            propertyId: UUID,
            preparePhoto: suspend () -> PreparedPhoto,
        ): Boolean {
            val current = state.value
            if (current.working || current.photos.size >= MAX_OBSERVATION_PHOTOS) return false
            mutableState.update { it.copy(working = true, failed = false) }
            taking =
                viewModelScope.launch {
                    val prepared = prepare(preparePhoto) ?: return@launch
                    try {
                        val photoId = if (current.photos.isEmpty()) photos.uploadNow(prepared, propertyId) else null
                        val answer = photoId?.let { suggestions.suggest(it) }
                        mutableState.update {
                            it.copy(
                                photos = it.photos + DefectPhoto(prepared, photoId, answer),
                                working = false,
                            )
                        }
                    } catch (e: CancellationException) {
                        prepared.discard()
                        throw e
                    }
                }
            return true
        }

        /** The dialog was closed: a photo that was not saved with a defect is deleted. */
        fun cancel() {
            stopTaking()
            state.value.photos.forEach { it.photo.discard() }
            mutableState.update { DefectPhotoState() }
        }

        /** Removes a shot from the unsaved defect. */
        fun remove(id: String) {
            state.value.photos
                .firstOrNull { it.photo.id == id }
                ?.photo
                ?.discard()
            mutableState.update { state -> state.copy(photos = state.photos.filterNot { it.photo.id == id }) }
        }

        /** The defect took its photos into the queue. */
        fun saved() = mutableState.update { DefectPhotoState() }

        private suspend fun prepare(preparePhoto: suspend () -> PreparedPhoto): PreparedPhoto? =
            try {
                preparePhoto()
            } catch (_: IOException) {
                photoFailed()
            } catch (_: IllegalArgumentException) {
                photoFailed()
            } catch (_: SecurityException) {
                photoFailed()
            }

        private fun photoFailed(): Nothing? {
            mutableState.update { it.copy(working = false, failed = true) }
            return null
        }

        private fun stopTaking() {
            taking?.cancel()
            taking = null
        }
    }
