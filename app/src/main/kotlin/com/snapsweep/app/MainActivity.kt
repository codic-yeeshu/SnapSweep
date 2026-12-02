package com.snapsweep.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.snapsweep.app.data.MediaStorePhotoSource
import com.snapsweep.app.data.SharedPrefsSettingsStore
import com.snapsweep.app.data.SqlitePhotoDecisionStore
import com.snapsweep.app.ui.common.AllCaughtUpScreen
import com.snapsweep.app.ui.common.LoadingScreen
import com.snapsweep.app.ui.common.PermissionRequestScreen
import com.snapsweep.app.ui.review.BatchReviewScreen
import com.snapsweep.app.ui.settings.SettingsScreen
import com.snapsweep.app.ui.swipe.SwipeScreen
import com.snapsweep.app.ui.theme.AmoledBlack
import com.snapsweep.app.ui.theme.SnapSweepTheme
import com.snapsweep.app.viewmodel.SnapSweepStage
import com.snapsweep.app.viewmodel.SnapSweepViewModel

class MainActivity : ComponentActivity() {

    private lateinit var photoSource: MediaStorePhotoSource
    private lateinit var decisionStore: SqlitePhotoDecisionStore
    private lateinit var settingsStore: SharedPrefsSettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        photoSource = MediaStorePhotoSource(applicationContext)
        decisionStore = SqlitePhotoDecisionStore(applicationContext)
        settingsStore = SharedPrefsSettingsStore(applicationContext)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            SnapSweepTheme {
                val vm: SnapSweepViewModel = viewModel(
                    factory = SnapSweepViewModel.Factory(
                        photoSource = photoSource,
                        decisionStore = decisionStore,
                        settingsStore = settingsStore,
                    ),
                )
                SnapSweepRoot(
                    viewModel = vm,
                    photoSource = photoSource,
                )
            }
        }
    }
}

private enum class PhotoAccessLevel {
    NONE,
    LIMITED,
    FULL,
}

@Composable
private fun SnapSweepRoot(
    viewModel: SnapSweepViewModel,
    photoSource: MediaStorePhotoSource,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var accessLevel by remember { mutableStateOf(checkPhotoAccess(context)) }
    var hasRequestedPermissionOnce by remember { mutableStateOf(false) }

    val requiredPermissions = remember {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
            )
            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasRequestedPermissionOnce = true
        val newLevel = checkPhotoAccess(context)
        accessLevel = newLevel
        if (newLevel != PhotoAccessLevel.NONE) {
            viewModel.loadPhotos()
        }
    }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onTrashRequestResult(confirmed = result.resultCode == Activity.RESULT_OK)
    }

    // Re-check permissions when returning from system Settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = checkPhotoAccess(context)
                if (updated != accessLevel) {
                    accessLevel = updated
                    if (updated != PhotoAccessLevel.NONE) {
                        viewModel.loadPhotos()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Initial load if permission is already granted.
    LaunchedEffect(accessLevel) {
        if (accessLevel != PhotoAccessLevel.NONE && uiState.stage is SnapSweepStage.Loading) {
            viewModel.loadPhotos()
        }
    }

    // Launch single Android Trash confirmation prompt when batch review commits.
    LaunchedEffect(Unit) {
        viewModel.trashRequests.collect { request ->
            runCatching {
                val intentSender = photoSource.createTrashIntentSender(request.photosToTrash)
                trashLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }.onFailure {
                viewModel.onTrashRequestResult(confirmed = false)
            }
        }
    }

    // Transient feedback messages.
    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeStatusMessage()
    }

    BackHandler(enabled = uiState.isSettingsOpen) {
        viewModel.closeSettings()
    }

    Scaffold(
        containerColor = AmoledBlack,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            when {
                accessLevel == PhotoAccessLevel.NONE -> {
                    val primaryPerm = requiredPermissions.first()
                    val permanentlyDenied = hasRequestedPermissionOnce &&
                        activity != null &&
                        !ActivityCompat.shouldShowRequestPermissionRationale(activity, primaryPerm)

                    PermissionRequestScreen(
                        permanentlyDenied = permanentlyDenied,
                        onRequestPermission = { permissionLauncher.launch(requiredPermissions) },
                        onOpenAppSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            context.startActivity(intent)
                        },
                    )
                }

                uiState.isSettingsOpen -> {
                    SettingsScreen(
                        settings = uiState.settings,
                        folders = uiState.folders,
                        onBatchSizeChange = viewModel::setBatchSize,
                        onSortOrderChange = viewModel::setSortOrder,
                        onToggleFolder = viewModel::toggleFolderIncluded,
                        onSelectAllFolders = viewModel::selectAllFolders,
                        onDeselectAllFolders = viewModel::deselectAllFolders,
                        onResetHistory = viewModel::resetReviewedHistory,
                        onBack = viewModel::closeSettings,
                    )
                }

                else -> {
                    when (val stage = uiState.stage) {
                        SnapSweepStage.Loading -> LoadingScreen()

                        is SnapSweepStage.Swiping -> SwipeScreen(
                            stage = stage,
                            isLimitedPhotoAccess = accessLevel == PhotoAccessLevel.LIMITED,
                            onRequestFullPhotoAccess = { permissionLauncher.launch(requiredPermissions) },
                            onSwipedKeep = viewModel::swipeKeep,
                            onSwipedTrash = viewModel::swipeTrash,
                            onUndo = viewModel::undoLastSwipe,
                            onOpenSettings = viewModel::openSettings,
                        )

                        is SnapSweepStage.BatchReview -> BatchReviewScreen(
                            stage = stage,
                            onToggleRescue = viewModel::toggleRescuePhoto,
                            onUndoLastSwipe = viewModel::undoLastSwipe,
                            onCommitBatch = viewModel::commitBatchReview,
                            onOpenSettings = viewModel::openSettings,
                        )

                        is SnapSweepStage.AllCaughtUp -> AllCaughtUpScreen(
                            stage = stage,
                            settings = uiState.settings,
                            onOpenSettings = viewModel::openSettings,
                        )
                    }
                }
            }
        }
    }
}

private fun checkPhotoAccess(context: android.content.Context): PhotoAccessLevel {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
            val hasFull = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES,
            ) == PackageManager.PERMISSION_GRANTED
            val hasSelected = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED
            when {
                hasFull -> PhotoAccessLevel.FULL
                hasSelected -> PhotoAccessLevel.LIMITED
                else -> PhotoAccessLevel.NONE
            }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) PhotoAccessLevel.FULL else PhotoAccessLevel.NONE
        }
        else -> {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) PhotoAccessLevel.FULL else PhotoAccessLevel.NONE
        }
    }
}
