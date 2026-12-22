package io.github.jgfyyvzss.xcsoaringscoring

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.jgfyyvzss.xcsoaringscoring.ui.AppViewModel
import io.github.jgfyyvzss.xcsoaringscoring.ui.screens.ContestListScreen
import io.github.jgfyyvzss.xcsoaringscoring.ui.screens.SettingsScreen
import io.github.jgfyyvzss.xcsoaringscoring.ui.screens.TaskListScreen
import io.github.jgfyyvzss.xcsoaringscoring.ui.screens.UploadScreen

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Cold start via the DustDevil.cloud redirect (e.g. the OS killed the
        // Activity while the Custom Tab was in front) delivers it here instead
        // of onNewIntent.
        intent?.data?.let(::handleDustDevilRedirectIfMatching)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppNavHost(viewModel, onStartDustDevilSignIn = ::launchDustDevilSignIn)
                }
            }
        }
    }

    // singleTask (see AndroidManifest.xml) routes the redirect here instead of
    // spinning up a second Activity instance and losing in-memory AppViewModel
    // state (ticked folders, selected contest, etc.) mid sign-in.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let(::handleDustDevilRedirectIfMatching)
    }

    private fun handleDustDevilRedirectIfMatching(uri: Uri) {
        if (uri.scheme == BuildConfig.OAUTH_REDIRECT_SCHEME && uri.host == BuildConfig.OAUTH_REDIRECT_HOST) {
            viewModel.handleDustDevilRedirect(uri)
        }
    }

    private fun launchDustDevilSignIn(url: String) {
        val uri = Uri.parse(url)
        try {
            CustomTabsIntent.Builder().build().launchUrl(this, uri)
        } catch (e: Exception) {
            // No browser on this device supports Custom Tabs - fall back to a
            // plain external browser rather than leaving the pilot stuck.
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
}

@Composable
private fun AppNavHost(viewModel: AppViewModel, onStartDustDevilSignIn: (String) -> Unit) {
    val navController: NavHostController = rememberNavController()
    val state by viewModel.uiState.collectAsState()

    val mediaTreePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.onMediaTreeChosen(uri)
        }
    }

    // Lets a pilot browse to a one-off folder of .igc files outside XCSoar's own
    // folders (e.g. Downloads) - read-only, not persisted (see browseIgcFolder()).
    val igcFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.browseIgcFolder(uri)
        }
    }

    // Persisted destination for .cup/.xctsk export (see docs/FEATURE-cup-xctsk-export.md)
    // - a separate grant from Android/media, independent of XCSoar being installed at
    // all. Hinted at Downloads as a starting point, not a hard destination - the pilot
    // can browse elsewhere; best-effort on stock/AOSP DocumentsUI, some OEM pickers may
    // ignore the hint and just open their own default location.
    val exportFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.onExportFolderChosen(uri)
        }
    }

    NavHost(navController = navController, startDestination = "contests") {
        composable("contests") {
            ContestListScreen(
                state = state,
                onContestClick = {
                    viewModel.selectContest(it)
                    navController.navigate("tasks")
                },
                onSettingsClick = { navController.navigate("settings") },
                onUploadClick = { navController.navigate("upload") },
                onRetry = { viewModel.loadContests() },
                onSelectTimeFrame = { viewModel.selectTimeFrame(it) },
                onCheckForUpdate = { viewModel.checkForUpdatedTask() },
                onConfirmUpdatedDownload = { viewModel.confirmUpdatedTaskDownload(it) },
                onDismissUpdateOutcome = { viewModel.dismissUpdateCheckOutcome() },
                onOpenLastDownloadedGroup = {
                    viewModel.openLastDownloadedGroup { navController.navigate("tasks") }
                },
                onClearLastDownloadedGroup = { viewModel.clearLastDownloadedGroup() },
                onDismissStatus = { viewModel.clearStatusMessage() },
                onDismissFirstRunHelp = { viewModel.dismissFirstRunHelp() }
            )
        }
        composable("tasks") {
            val contest = state.selectedContest
            if (contest != null) {
                TaskListScreen(
                    contest = contest,
                    state = state,
                    onBack = {
                        viewModel.clearSelectedContest()
                        navController.popBackStack()
                    },
                    onSelectClass = { viewModel.selectClass(it) },
                    onDownloadGroup = { viewModel.downloadTaskGroup(it) },
                    onDownloadWaypoints = { viewModel.downloadWaypoints() },
                    onDismissStatus = { viewModel.clearStatusMessage() }
                )
            }
        }
        composable("settings") {
            SettingsScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onToggleDownloadAllAlternates = { viewModel.setDownloadAllAlternates(it) },
                onToggleFolder = { viewModel.toggleFolderSelected(it.doc) },
                onChooseMediaFolder = {
                    // Point the system picker at Android/media as a starting hint.
                    mediaTreePicker.launch(null)
                },
                onToggleSaveCup = { viewModel.setSaveCupEnabled(it) },
                onToggleSaveXctsk = { viewModel.setSaveXctskEnabled(it) },
                onChooseExportFolder = {
                    exportFolderPicker.launch(
                        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
                    )
                },
                onSaveEntryAddress = {
                    viewModel.saveEntryAddress(it)
                    navController.popBackStack()
                },
                onSaveExpertKeys = { taskKey, uploadKey ->
                    viewModel.saveExpertKeys(taskKey, uploadKey)
                    navController.popBackStack()
                },
                onStartDustDevilSignIn = {
                    viewModel.dustDevilSignInUrl()?.let(onStartDustDevilSignIn)
                },
                onCancelDustDevilSignIn = { viewModel.cancelDustDevilSignIn() },
                onSignOutDustDevil = { viewModel.signOutDustDevil() },
                onDismissDustDevilError = { viewModel.dismissDustDevilError() }
            )
        }
        composable("upload") {
            UploadScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onRefresh = { viewModel.refreshIgcFiles() },
                onBrowseFolder = { igcFolderPicker.launch(null) },
                onSelectFile = { viewModel.selectFileForUpload(it) },
                onCancelPending = { viewModel.cancelPendingUpload() },
                onConfirmUpload = { viewModel.confirmUpload() },
                onDismissOutcome = { viewModel.dismissUploadOutcome() },
                onSelectDustDevilEntry = { viewModel.selectDustDevilEntry(it) }
            )
        }
    }
}
