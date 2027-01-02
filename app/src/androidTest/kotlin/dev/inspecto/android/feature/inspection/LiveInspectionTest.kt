package dev.inspecto.android.feature.inspection

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.StringRes
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.core.content.IntentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.inspecto.android.BuildConfig
import dev.inspecto.android.MainActivity
import dev.inspecto.android.R
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataInputStream
import java.io.File
import java.util.UUID

/** Opt-in test against the local compose stack, with a unique account and a generated camera photo. */
@RunWith(AndroidJUnit4::class)
class LiveInspectionTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun recordsDefectWithPhotoDownloadsPdfAndResolvesDefectOnRepeatInspection() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("inspectoLive") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val inspection = InspectionUi(compose, context)
        val account = LiveAccount()
        val mediaActivities = TestMediaActivities(context)
        val reports = File(context.cacheDir, "reports")
        val existing = reports.listFiles().orEmpty().toSet()

        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 37) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        }
        instrumentation.addMonitor(mediaActivities)
        val scenario =
            runCatching {
                ActivityScenario.launch(MainActivity::class.java).use {
                    inspection.register(account)
                    inspection.createProperty()
                    inspection.startInspection("Первичный осмотр T-701")
                    inspection.recordDefect()
                    inspection.completeInspection()
                    inspection.downloadReport(reports, existing)
                    inspection.startInspection("Повторный осмотр T-701")
                    inspection.resolveDefect()
                }
            }
        instrumentation.removeMonitor(mediaActivities)
        reports
            .listFiles()
            .orEmpty()
            .filter { it !in existing }
            .forEach { it.delete() }

        val cleanupFailure = runCatching(account::delete).exceptionOrNull()
        scenario.exceptionOrNull()?.let { failure ->
            cleanupFailure?.let(failure::addSuppressed)
            throw failure
        }
        cleanupFailure?.let { throw it }
    }
}

@OptIn(ExperimentalTestApi::class)
private class InspectionUi(
    private val screen: ComposeTestRule,
    private val context: Context,
) {
    fun register(account: LiveAccount) {
        val properties = text(R.string.properties_title)
        val register = text(R.string.auth_to_register)
        screen.waitUntilAtLeastOneExists(hasText(properties) or hasText(register), TIMEOUT)
        check(screen.onAllNodes(hasText(properties)).fetchSemanticsNodes().isEmpty()) {
            "Sign out of Inspecto on the test emulator before starting the live scenario."
        }
        tap(R.string.auth_to_register)
        input(R.string.auth_full_name, "Проверка T-701")
        input(R.string.auth_email, account.email)
        input(R.string.auth_password, account.password)
        tap(R.string.auth_sign_up, scroll = true)
        account.registrationSubmitted = true
        // The auth graph can disappear before the signed-in graph is attached.
        screen.waitUntil(TIMEOUT) {
            screen.onAllNodes(hasText(properties)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    fun createProperty() {
        tap(R.string.property_add)
        input(R.string.property_name, PROPERTY)
        input(R.string.property_address, "Воронеж, тестовый адрес")
        tap(R.string.save, scroll = true)
        tap(R.string.room_add)
        input(R.string.room_name, "Кухня T-701")
        tap(R.string.save)
        screen.waitUntilAtLeastOneExists(hasText("Кухня T-701"), TIMEOUT)
    }

    fun startInspection(title: String) {
        tap(R.string.inspection_new)
        input(R.string.inspection_title_field, title)
        screen.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.inspection_create)))
        tap(R.string.inspection_create)
        tap(R.string.inspection_start)
        screen.waitUntilAtLeastOneExists(hasText(text(R.string.inspection_status_in_progress)), TIMEOUT)
    }

    fun recordDefect() {
        val add = text(R.string.defect_add)
        screen.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(add))
        tap(R.string.defect_add)
        input(R.string.defect_title_field, DEFECT)
        tap(R.string.defect_photo_take)
        screen.waitUntilAtLeastOneExists(hasText(text(R.string.defect_photo_attached)), TIMEOUT)
        tap(R.string.defect_photo_retake)
        val twoShots = context.getString(R.string.defect_photo_count, 2, 5)
        screen.waitUntilAtLeastOneExists(hasText(twoShots), TIMEOUT)
        tap(R.string.defect_category, scroll = true)
        val crack = hasText("Трещина") or hasText("Crack")
        screen.waitUntilAtLeastOneExists(crack, TIMEOUT)
        screen.onNode(crack).performClick()
        tap(R.string.save)
        screen.waitUntilAtLeastOneExists(hasText(DEFECT), TIMEOUT)
        val photoCount = context.getString(R.string.photo_button_of, 2, 5)
        screen.waitUntilAtLeastOneExists(hasText(photoCount, substring = true), TIMEOUT)
    }

    fun completeInspection() {
        val complete = text(R.string.inspection_complete)
        tap(R.string.inspection_complete)
        screen.onNode(hasText(complete) and hasAnyAncestor(isDialog())).performClick()
        screen.waitUntilAtLeastOneExists(hasText(text(R.string.reports_title)), TIMEOUT)
    }

    fun downloadReport(
        reports: File,
        existing: Set<File>,
    ) {
        tap(R.string.reports_title)
        tap(R.string.report_order)
        screen.waitUntilAtLeastOneExists(hasText(text(R.string.report_open)), REPORT_TIMEOUT)
        tap(R.string.report_open)
        screen.waitUntil(
            REPORT_TIMEOUT,
        ) { reports.listFiles().orEmpty().any { it !in existing && it.extension == "pdf" } }
        val downloaded = reports.listFiles().orEmpty().single { it !in existing && it.extension == "pdf" }
        val header = ByteArray(5)
        DataInputStream(downloaded.inputStream()).use { it.readFully(header) }
        assertEquals("%PDF-", header.decodeToString())
        tap(R.string.back)
        tap(R.string.back)
    }

    fun resolveDefect() {
        screen.waitUntilAtLeastOneExists(hasText(DEFECT), TIMEOUT)
        tap(R.string.open_defect_resolved)
        val decision = text(R.string.open_defect_resolved)
        screen.waitUntilAtLeastOneExists(hasText(decision) and isSelected(), TIMEOUT)
        completeInspection()
        tap(R.string.back)
        tap(R.string.compare_open)
        val resolved = context.getString(R.string.compare_count, text(R.string.compare_state_resolved), 1)
        screen.waitUntilAtLeastOneExists(hasText(resolved), TIMEOUT)
        screen.onNodeWithText(resolved).assertIsDisplayed()
        tap(R.string.back)
        tap(R.string.back)
        tap(R.string.sign_out)
    }

    private fun tap(
        @StringRes label: Int,
        scroll: Boolean = false,
    ) {
        val value = text(label)
        val action = hasText(value) and hasClickAction() and isEnabled()
        screen.waitUntilAtLeastOneExists(action, TIMEOUT)
        val node = screen.onNode(action)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    private fun input(
        @StringRes label: Int,
        value: String,
    ) {
        val field = hasText(text(label)) and hasSetTextAction()
        screen.waitUntilAtLeastOneExists(field, TIMEOUT)
        screen.onNode(field).performTextInput(value)
    }

    private fun text(
        @StringRes label: Int,
    ): String = context.getString(label)

    private companion object {
        const val TIMEOUT = 15_000L
        const val REPORT_TIMEOUT = 45_000L
        const val PROPERTY = "Квартира T-701"
        const val DEFECT = "Скол штукатурки T-701"
    }
}

/** Replaces external activities while keeping the app's camera result, upload and PDF download paths. */
private class TestMediaActivities(
    private val context: Context,
) : Instrumentation.ActivityMonitor() {
    override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
        when {
            intent.action == MediaStore.ACTION_IMAGE_CAPTURE -> {
                val uri =
                    checkNotNull(IntentCompat.getParcelableExtra(intent, MediaStore.EXTRA_OUTPUT, Uri::class.java))
                val photo = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
                photo.eraseColor(Color.LTGRAY)
                checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
                    check(photo.compress(Bitmap.CompressFormat.JPEG, 85, output))
                }
                Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            }
            intent.action == Intent.ACTION_VIEW && intent.type == "application/pdf" ->
                Instrumentation.ActivityResult(Activity.RESULT_OK, null)
            else -> null
        }
}

/** Cleanup only the account generated by this test, including when a later assertion fails. */
private class LiveAccount {
    val email = "t701-android-${UUID.randomUUID()}@example.com"
    val password = "Inspecto-${UUID.randomUUID()}-42"
    var registrationSubmitted = false

    fun delete() {
        if (!registrationSubmitted) return
        val http = OkHttpClient()
        val login =
            Request
                .Builder()
                .url(BuildConfig.API_BASE_URL + "auth/login")
                .post(json("email" to email, "password" to password, "client" to "android"))
                .build()
        val token =
            http.newCall(login).execute().use { response ->
                if (response.code == 401) return
                check(response.isSuccessful) { "Test cleanup login returned ${response.code}" }
                JSONObject(checkNotNull(response.body).string()).getString("accessToken")
            }
        val delete =
            Request
                .Builder()
                .url(BuildConfig.API_BASE_URL + "users/me")
                .header("Authorization", "Bearer $token")
                .delete(json("password" to password))
                .build()
        http.newCall(delete).execute().use { check(it.code == 202) { "Test account deletion returned ${it.code}" } }
    }

    private fun json(vararg fields: Pair<String, String>) =
        JSONObject(mapOf(*fields)).toString().toRequestBody("application/json".toMediaType())
}
