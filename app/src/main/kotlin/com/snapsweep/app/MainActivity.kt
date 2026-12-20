package com.snapsweep.app

import android.Manifest
import android.app.Activity
import android.content.Context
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
import coil.Coil
import coil.ImageLoader
import com.snapsweep.app.data.MediaStorePhotoSource
import com.snapsweep.app.data.SharedPrefsSettingsStore
import com.snapsweep.app.data.SqlitePhotoDecisionStore
import com.snapsweep.app.domain.MediaFilter
import com.snapsweep.app.ui.common.AllCaughtUpScreen
import com.snapsweep.app.ui.common.LoadingScreen
import com.snapsweep.app.ui.common.PermissionRequestScreen
import com.snapsweep.app.ui.common.VideoThumbnailFetcher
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

        configureImageLoaderIfNeeded(applicationContext)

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

    companion object {
        @Volatile
        private var imageLoaderConfigured = false

        private fun configureImageLoaderIfNeeded(appContext: Context) {
            if (imageLoaderConfigured) return
            synchronized(this) {
                if (imageLoaderConfigured) return
                val loader = ImageLoader.Builder(appContext)
                    .components {
                        add(VideoThumbnailFetcher.Factory())
                    }
                    .build()
                Coil.setImageLoader(loader)
                imageLoaderConfigured = true
            }
        }
    }
}

internal data class MediaAccessState(
    val hasImagesFull: Boolean,
    val hasVideosFull: Boolean,
    val hasLimitedVisual: Boolean,
) {
    val hasAnyAccess: Boolean
        get() = hasImagesFull || hasVideosFull || hasLimitedVisual

    val isLimitedOnly: Boolean
        get() = hasLimitedVisual && !hasImagesFull && !hasVideosFull

    // On Android 14+, granting READ_MEDIA_IMAGES also grants READ_MEDIA_VISUAL_USER_SELECTED,
    // so check !hasVideosFull directly rather than gating on !hasLimitedVisual.
    fun needsVideoPermission(
        filter: MediaFilter,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU &&
        filter != MediaFilter.PHOTOS_ONLY &&
        !hasVideosFull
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

    var accessState by remember { mutableStateOf(checkMediaAccess(context)) }
    var hasRequestedPermissionOnce by remember { mutableStateOf(false) }
    var isAppResumed by remember { mutableStateOf(true) }

    val requiredPermissions = remember {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
            )
        }
    }

    val photoPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    val videoPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    val openAppSettings: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        context.startActivity(intent)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasRequestedPermissionOnce = true
        val newState = checkMediaAccess(context)
        accessState = newState
        if (newState.hasAnyAccess) {
            viewModel.loadPhotos()
        }
    }

    val photoPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val newState = checkMediaAccess(context)
        accessState = newState
        if (granted || newState.hasImagesFull) {
            viewModel.loadPhotos()
        } else if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, photoPermission)) {
            openAppSettings()
        }
    }

    val videoPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val newState = checkMediaAccess(context)
        accessState = newState
        if (granted || newState.hasVideosFull) {
            viewModel.loadPhotos()
        } else if (activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, videoPermission)) {
            openAppSettings()
        }
    }

    val requestPhotoPermission: () -> Unit = {
        photoPermissionLauncher.launch(photoPermission)
    }

    val requestVideoPermission: () -> Unit = {
        videoPermissionLauncher.launch(videoPermission)
    }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onTrashRequestResult(confirmed = result.resultCode == Activity.RESULT_OK)
    }

    // Track foreground state for pausing videos and re-checking permissions on return from Settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppResumed = true
                    val updated = checkMediaAccess(context)
                    if (updated != accessState) {
                        accessState = updated
                        if (updated.hasAnyAccess) {
                            viewModel.loadPhotos()
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isAppResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Initial load if permission is already granted.
    LaunchedEffect(accessState.hasAnyAccess) {
        if (accessState.hasAnyAccess && uiState.stage is SnapSweepStage.Loading) {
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

    val needsVideoPermission = accessState.needsVideoPermission(uiState.settings.mediaFilter)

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
                !accessState.hasAnyAccess -> {
                    val primaryPerm = requiredPermissions.first()
                    val permanentlyDenied = hasRequestedPermissionOnce &&
                        activity != null &&
                        !ActivityCompat.shouldShowRequestPermissionRationale(activity, primaryPerm)

                    PermissionRequestScreen(
                        permanentlyDenied = permanentlyDenied,
                        onRequestPermission = { permissionLauncher.launch(requiredPermissions) },
                        onOpenAppSettings = openAppSettings,
                    )
                }

                uiState.isSettingsOpen -> {
                    SettingsScreen(
                        settings = uiState.settings,
                        folders = uiState.folders,
                        hasPhotoAccess = accessState.hasImagesFull,
                        hasVideoAccess = accessState.hasVideosFull,
                        isLimitedAccess = accessState.isLimitedOnly,
                        onRequestPhotoPermission = requestPhotoPermission,
                        onRequestVideoPermission = requestVideoPermission,
                        onOpenAppSettings = openAppSettings,
                        onMediaFilterChange = viewModel::setMediaFilter,
                        onAutoplayVideosChange = viewModel::setAutoplayVideos,
                        onStartVideosMutedChange = viewModel::setStartVideosMuted,
                        onLoopVideosChange = viewModel::setLoopVideos,
                        onDefaultPlaybackSpeedChange = viewModel::setDefaultPlaybackSpeed,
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
                            settings = uiState.settings,
                            isPlaybackActive = isAppResumed && !uiState.isSettingsOpen,
                            isLimitedPhotoAccess = accessState.isLimitedOnly,
                            needsVideoPermission = needsVideoPermission,
                            onRequestFullPhotoAccess = { permissionLauncher.launch(requiredPermissions) },
                            onRequestVideoPermission = requestVideoPermission,
                            onSwipedKeep = viewModel::swipeKeep,
                            onSwipedTrash = viewModel::swipeTrash,
                            onSwipedSkip = viewModel::swipeSkip,
                            onUndo = viewModel::undoLastSwipe,
                            onOpenSettings = viewModel::openSettings,
                        )

                        is SnapSweepStage.BatchReview -> BatchReviewScreen(
                            stage = stage,
                            settings = uiState.settings,
                            isAppResumed = isAppResumed,
                            onToggleRescue = viewModel::toggleRescuePhoto,
                            onUndoLastSwipe = viewModel::undoLastSwipe,
                            onCommitBatch = viewModel::commitBatchReview,
                            onOpenSettings = viewModel::openSettings,
                        )

                        is SnapSweepStage.AllCaughtUp -> AllCaughtUpScreen(
                            stage = stage,
                            settings = uiState.settings,
                            needsVideoPermission = needsVideoPermission,
                            onRequestVideoPermission = requestVideoPermission,
                            onReviewSkipped = viewModel::reviewSkippedItems,
                            onOpenSettings = viewModel::openSettings,
                        )
                    }
                }
            }
        }
    }
}

private fun checkMediaAccess(context: Context): MediaAccessState {
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
            val hasImages = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES,
            ) == PackageManager.PERMISSION_GRANTED
            val hasVideos = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VIDEO,
            ) == PackageManager.PERMISSION_GRANTED
            val hasSelected = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED
            MediaAccessState(
                hasImagesFull = hasImages,
                hasVideosFull = hasVideos,
                hasLimitedVisual = hasSelected,
            )
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            val hasImages = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES,
            ) == PackageManager.PERMISSION_GRANTED
            val hasVideos = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VIDEO,
            ) == PackageManager.PERMISSION_GRANTED
            MediaAccessState(
                hasImagesFull = hasImages,
                hasVideosFull = hasVideos,
                hasLimitedVisual = false,
            )
        }
        else -> {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            MediaAccessState(
                hasImagesFull = granted,
                hasVideosFull = granted,
                hasLimitedVisual = false,
            )
        }
    }
}
