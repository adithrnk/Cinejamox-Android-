package com.sini.sini.jamox

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.sini.sini.jamox.databinding.ActivityMainBinding
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var isPageReady = false
    private var hasMainFrameError = false

    // Fullscreen HTML5 / YouTube / Drive video state
    private var customVideoView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    // File upload state
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    // Runtime permission queue for WebRTC / WebView camera & mic
    private var pendingWebPermissionRequest: PermissionRequest? = null

    private val cinemaBackgroundColor = Color.parseColor("#08080c")
    private var systemBarColor = cinemaBackgroundColor

    private val allowedInAppHosts = setOf(
        BuildConfig.PRIMARY_HOST,
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com",
        "googlevideo.com",
        "drive.google.com",
        "docs.google.com",
        "accounts.google.com",
        "googleusercontent.com",
        "vimeo.com",
        "player.vimeo.com",
        "dailymotion.com",
        "www.dailymotion.com",
        "streamable.com"
    )

    private val trustedPermissionOrigins = setOf(
        BuildConfig.PRIMARY_HOST
    )

    private val noCacheHeaders = mapOf(
        "Cache-Control" to "no-cache, no-store, must-revalidate",
        "Pragma" to "no-cache",
        "Expires" to "0"
    )

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback ?: return@registerForActivityResult
            filePathCallback = null

            val uris = if (result.resultCode == RESULT_OK) {
                parseFileChooserResult(result.data)
            } else {
                null
            }
            callback.onReceiveValue(uris)
        }

    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val request = pendingWebPermissionRequest ?: return@registerForActivityResult
            pendingWebPermissionRequest = null

            val grantedResources = mutableListOf<String>()
            for (resource in request.resources) {
                when (resource) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                        val granted = grants[Manifest.permission.CAMERA] == true ||
                            hasPermission(Manifest.permission.CAMERA)
                        if (granted) grantedResources.add(resource)
                    }
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                        val granted = grants[Manifest.permission.RECORD_AUDIO] == true ||
                            hasPermission(Manifest.permission.RECORD_AUDIO)
                        if (granted) grantedResources.add(resource)
                    }
                }
            }
            if (grantedResources.isNotEmpty()) {
                request.grant(grantedResources.toTypedArray())
            } else {
                request.deny()
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private lateinit var connectivityManager: ConnectivityManager
    private val credentialManager by lazy { CredentialManager.create(this) }
    private var googleSignInInProgress = false
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                updateCacheMode()
                if (hasMainFrameError) {
                    loadSite(fresh = true)
                }
            }
        }

        override fun onLost(network: Network) {
            runOnUiThread { updateCacheMode() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Install AndroidX SplashScreen with solid #08080c background before super.onCreate
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        // True edge-to-edge with light icons over dark #08080c system bars
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        window.decorView.setBackgroundColor(cinemaBackgroundColor)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Keep native splash visible briefly until first paint starts (max fallback safety)
        splashScreen.setKeepOnScreenCondition { !isPageReady && !hasMainFrameError }
        binding.root.postDelayed({ isPageReady = true }, 1800L)

        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        registerNetworkCallback()
        createNotificationChannel()
        requestNotificationPermissionIfNeeded()

        configureSwipeRefresh()
        configureWebView()
        configureErrorOverlay()
        configureBackNavigation()

        if (savedInstanceState != null) {
            binding.webView.restoreState(savedInstanceState)
            isPageReady = true
        } else {
            loadSite(fresh = true)
        }
    }

    private fun configureSwipeRefresh() {
        binding.swipeRefresh.setColorSchemeColors(Color.parseColor("#e11d48"))
        binding.swipeRefresh.setProgressBackgroundColorSchemeColor(Color.parseColor("#14141d"))
        binding.swipeRefresh.setOnRefreshListener {
            loadSite(fresh = true, reloadCurrent = true)
        }
        // Only enable pull-to-refresh when WebView is scrolled to the very top
        binding.swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            customVideoView != null || binding.webView.scrollY > 0
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val webView = binding.webView
        webView.setBackgroundColor(cinemaBackgroundColor)
        webView.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        configureLeftEdgeSwipeBack(webView)
        webView.addJavascriptInterface(NativeNotificationBridge(), "CinejamoxNotifications")
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()) {
            webView.addJavascriptInterface(NativeGoogleAuthBridge(), "CinejamoxAndroid")
        }

        // Enable cookies & third-party cookies for YouTube / Google Drive embeds
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            allowContentAccess = true
            // Security: disallow direct file:// access; uploads use content URIs via onShowFileChooser
            allowFileAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            textZoom = 100
        }

        updateCacheMode()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase() ?: return false

                if (scheme == "http" || scheme == "https") {
                    val host = uri.host?.lowercase() ?: return false
                    if (isHostAllowedInApp(host)) {
                        // Prefer HTTPS for our own site
                        return false
                    }
                    openExternalUri(uri)
                    return true
                }

                // Handle intent://, mailto:, tel:, market:// safely
                if (scheme == "intent") {
                    return handleIntentUri(uri.toString())
                }

                openExternalUri(uri)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                hasMainFrameError = false
                binding.errorOverlay.visibility = View.GONE
                binding.progressBar.visibility = View.VISIBLE
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                super.onPageCommitVisible(view, url)
                isPageReady = true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                isPageReady = true
                binding.progressBar.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false
                CookieManager.getInstance().flush()
                updateSystemBarsFromWebsiteTheme()
                installWebsiteNotificationHooks()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    isPageReady = true
                    hasMainFrameError = true
                    binding.swipeRefresh.isRefreshing = false
                    binding.progressBar.visibility = View.GONE
                    binding.errorOverlay.visibility = View.VISIBLE
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // Strictly reject invalid TLS certificates
                handler.cancel()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                binding.progressBar.progress = newProgress
                binding.progressBar.visibility = if (newProgress in 1..99) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customVideoView != null) {
                    callback.onCustomViewHidden()
                    return
                }

                previousOrientation = requestedOrientation
                customVideoView = view
                customViewCallback = callback

                binding.fullscreenContainer.apply {
                    addView(
                        view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    visibility = View.VISIBLE
                }
                binding.contentContainer.visibility = View.GONE
                binding.swipeRefresh.isEnabled = false

                // Keep screen awake & switch to sensor landscape for cinema fullscreen
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                setImmersiveSystemBars(hidden = true)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                // Cancel any previously pending callback so <input type="file"> never freezes
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback

                val acceptTypes = params.acceptTypes
                    .filter { it.isNotBlank() }
                    .flatMap { it.split(",") }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }

                val contentIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    val mimeTypes = acceptTypes.mapNotNull(::normalizeAcceptType).distinct()
                    type = if (mimeTypes.size == 1) mimeTypes.first() else "*/*"
                    if (mimeTypes.size > 1) {
                        putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
                    }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }

                val extraIntents = mutableListOf<Intent>()
                if (params.isCaptureEnabled && hasPermission(Manifest.permission.CAMERA)) {
                    extraIntents.add(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
                    extraIntents.add(Intent(MediaStore.ACTION_VIDEO_CAPTURE))
                }

                val chooser = Intent(Intent.ACTION_CHOOSER).apply {
                    putExtra(Intent.EXTRA_INTENT, contentIntent)
                    putExtra(Intent.EXTRA_TITLE, getString(R.string.file_chooser_title))
                    if (extraIntents.isNotEmpty()) {
                        putExtra(Intent.EXTRA_INITIAL_INTENTS, extraIntents.toTypedArray())
                    }
                }

                return try {
                    fileChooserLauncher.launch(chooser)
                    true
                } catch (_: ActivityNotFoundException) {
                    filePathCallback = null
                    callback.onReceiveValue(null)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.no_file_app),
                        Toast.LENGTH_SHORT
                    ).show()
                    false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val origin = request.origin
                    val host = origin?.host?.lowercase()
                    val isTrustedHttps = origin?.scheme.equals("https", ignoreCase = true) &&
                        host != null &&
                        trustedPermissionOrigins.any { trusted ->
                            host == trusted || host.endsWith(".$trusted")
                        }

                    if (!isTrustedHttps) {
                        request.deny()
                        return@runOnUiThread
                    }

                    val neededPermissions = mutableListOf<String>()
                    for (resource in request.resources) {
                        when (resource) {
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                                if (!hasPermission(Manifest.permission.CAMERA)) {
                                    neededPermissions.add(Manifest.permission.CAMERA)
                                }
                            }
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                                if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
                                    neededPermissions.add(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        }
                    }

                    if (neededPermissions.isEmpty()) {
                        val allowed = request.resources.filter {
                            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE ||
                                it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                        }
                        if (allowed.isNotEmpty()) {
                            request.grant(allowed.toTypedArray())
                        } else {
                            request.deny()
                        }
                    } else {
                        pendingWebPermissionRequest?.deny()
                        pendingWebPermissionRequest = request
                        mediaPermissionLauncher.launch(neededPermissions.toTypedArray())
                    }
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingWebPermissionRequest == request) {
                    pendingWebPermissionRequest = null
                }
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                // Route target="_blank" links cleanly instead of dropping them
                val href = view.hitTestResult.extra ?: return false
                val uri = Uri.parse(href)
                val host = uri.host?.lowercase()
                if (uri.scheme == "https" && host != null && isHostAllowedInApp(host)) {
                    view.loadUrl(href)
                } else {
                    openExternalUri(uri)
                }
                return false
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            enqueueDownload(url, userAgent, contentDisposition, mimetype)
        }
    }

    private fun normalizeAcceptType(type: String): String? {
        if (type == "*/*" || type.contains('/')) return type
        val extension = type.substringAfterLast('.', "").lowercase()
        return extension
            .takeIf { it.isNotBlank() }
            ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun showNativeNotification(message: String, notificationId: Int) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return

        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        manager.notify(notificationId, notification)
    }

    private fun installWebsiteNotificationHooks() {
        val url = Uri.parse(binding.webView.url.orEmpty())
        if (
            url.scheme != "https" ||
            !url.host.equals(BuildConfig.PRIMARY_HOST, ignoreCase = true)
        ) {
            return
        }

        val script = """
            (() => {
              if (window.__cinejamoxNativeNotificationsInstalled) return;
              window.__cinejamoxNativeNotificationsInstalled = true;
              const bridge = window.CinejamoxNotifications;
              if (!bridge) return;

              try {
                bridge.onWebsiteVersion(localStorage.getItem("cjx_build_ver") || "");
              } catch (_) {}

              const isVisible = (element) => !!element &&
                !element.classList.contains("hidden") &&
                getComputedStyle(element).display !== "none";
              const isMaintenanceOn = () =>
                document.documentElement.classList.contains("maint-boot-lock") ||
                isVisible(document.getElementById("maintenanceOverlay")) ||
                isVisible(document.getElementById("bossMaintenanceBanner"));
              let maintenanceWasOn = isMaintenanceOn();
              const observer = new MutationObserver(() => {
                const maintenanceIsOn = isMaintenanceOn();
                if (maintenanceIsOn && !maintenanceWasOn) {
                  bridge.onMaintenanceEnabled();
                }
                maintenanceWasOn = maintenanceIsOn;
              });
              observer.observe(document.documentElement, {
                attributes: true,
                attributeFilter: ["class", "style"],
                childList: true,
                subtree: true
              });

              if ("serviceWorker" in navigator) {
                navigator.serviceWorker.ready.then((registration) => {
                  registration.addEventListener("updatefound", () => {
                    const worker = registration.installing;
                    if (!worker) return;
                    const isUpdate = !!navigator.serviceWorker.controller;
                    worker.addEventListener("statechange", () => {
                      if (isUpdate && worker.state === "installed") {
                        bridge.onWebsiteUpdated();
                      }
                    });
                  });
                  window.setInterval(() => {
                    if (document.visibilityState === "visible") {
                      registration.update().catch(() => {});
                    }
                  }, 60000);
                }).catch(() => {});
              }
            })();
        """.trimIndent()
        binding.webView.evaluateJavascript(script, null)
    }

    private fun configureErrorOverlay() {
        binding.retryButton.setOnClickListener {
            binding.errorOverlay.visibility = View.GONE
            loadSite(fresh = true, reloadCurrent = binding.webView.url != null)
        }
    }

    private fun configureBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customVideoView != null -> exitFullscreenVideo()
                    binding.webView.canGoBack() -> binding.webView.goBack()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    inner class NativeNotificationBridge {
        @JavascriptInterface
        fun onWebsiteVersion(version: String) {
            val normalizedVersion = version.take(80).trim()
            if (normalizedVersion.isBlank()) return
            runOnUiThread {
                if (!isTrustedWebsite()) return@runOnUiThread
                val preferences = getSharedPreferences(NOTIFICATION_PREFERENCES, Context.MODE_PRIVATE)
                val previousVersion = preferences.getString(KEY_WEBSITE_VERSION, null)
                preferences.edit().putString(KEY_WEBSITE_VERSION, normalizedVersion).apply()
                if (previousVersion != null && previousVersion != normalizedVersion) {
                    showNativeNotification(
                        getString(R.string.new_update_notification),
                        NOTIFICATION_ID_UPDATE
                    )
                }
            }
        }

        @JavascriptInterface
        fun onWebsiteUpdated() {
            runOnUiThread {
                if (!isTrustedWebsite()) return@runOnUiThread
                showNativeNotification(
                    getString(R.string.new_update_notification),
                    NOTIFICATION_ID_UPDATE
                )
            }
        }

        @JavascriptInterface
        fun onMaintenanceEnabled() {
            runOnUiThread {
                if (!isTrustedWebsite()) return@runOnUiThread
                showNativeNotification(
                    getString(R.string.maintenance_notification),
                    NOTIFICATION_ID_MAINTENANCE
                )
            }
        }
    }

    inner class NativeGoogleAuthBridge {
        @JavascriptInterface
        fun signInWithGoogle() {
            runOnUiThread {
                if (!isTrustedWebsite()) {
                    dispatchGoogleAuthError("Google Sign-In is only available on the CINEJAMOX site.")
                    return@runOnUiThread
                }
                startNativeGoogleSignIn()
            }
        }
    }

    private fun isTrustedWebsite(): Boolean {
        val pageUri = Uri.parse(binding.webView.url.orEmpty())
        return pageUri.scheme == "https" &&
            pageUri.host.equals(BuildConfig.PRIMARY_HOST, ignoreCase = true)
    }

    private fun startNativeGoogleSignIn() {
        if (googleSignInInProgress) return
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) {
            dispatchGoogleAuthError("Google Sign-In is not configured for this app.")
            return
        }
        googleSignInInProgress = true
        requestGoogleCredential(useSignInButtonOption = true)
    }

    private fun requestGoogleCredential(useSignInButtonOption: Boolean) {
        try {
            val googleOption = if (useSignInButtonOption) {
                GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
            } else {
                GetGoogleIdOption.Builder()
                    .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .build()
            }
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()

            credentialManager.getCredentialAsync(
                this,
                request,
                null,
                ContextCompat.getMainExecutor(this),
                object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                    override fun onResult(result: GetCredentialResponse) {
                        googleSignInInProgress = false
                        val credential: Credential = result.credential
                        if (
                            credential !is CustomCredential ||
                            credential.type !=
                            GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                        ) {
                            dispatchGoogleAuthError(
                                "Google returned an unsupported sign-in credential."
                            )
                            return
                        }

                        try {
                            val idToken =
                                GoogleIdTokenCredential.createFrom(credential.data).idToken
                            dispatchGoogleAuthEvent("cinejamox:native-google-token", idToken)
                        } catch (error: Exception) {
                            dispatchGoogleAuthError(
                                error.message ?: "Could not read the Google sign-in credential."
                            )
                        }
                    }

                    override fun onError(error: GetCredentialException) {
                        if (useSignInButtonOption && error is NoCredentialException) {
                            requestGoogleCredential(useSignInButtonOption = false)
                            return
                        }

                        googleSignInInProgress = false
                        dispatchGoogleAuthError(
                            when (error) {
                                is GetCredentialCancellationException ->
                                    "Google account selection was closed. Tap Continue with Google to retry."
                                is NoCredentialException ->
                                    "No Google account is available on this device. Add a Google account and try again."
                                else ->
                                    "Google Sign-In could not start. Verify the app's OAuth client and signing certificate are registered in Firebase."
                            }
                        )
                    }
                }
            )
        } catch (_: Exception) {
            googleSignInInProgress = false
            dispatchGoogleAuthError(
                "Google Sign-In could not start. Verify the app's OAuth client and signing certificate are registered in Firebase."
            )
        }
    }

    private fun dispatchGoogleAuthError(message: String) {
        dispatchGoogleAuthEvent("cinejamox:native-google-error", message)
    }

    private fun dispatchGoogleAuthEvent(eventName: String, detail: String) {
        val currentUri = Uri.parse(binding.webView.url.orEmpty())
        if (
            currentUri.scheme != "https" ||
            !currentUri.host.equals(BuildConfig.PRIMARY_HOST, ignoreCase = true)
        ) {
            return
        }
        val script = "window.dispatchEvent(new CustomEvent(" +
            "${JSONObject.quote(eventName)}, { detail: ${JSONObject.quote(detail)} }));"
        binding.webView.evaluateJavascript(script, null)
    }

    private fun configureLeftEdgeSwipeBack(webView: WebView) {
        val density = resources.displayMetrics.density
        val edgeWidth = 24f * density
        val swipeDistance = 80f * density
        var startX = 0f
        var startY = 0f
        var startedAtLeftEdge = false

        webView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    startedAtLeftEdge = startX <= edgeWidth
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val deltaX = event.x - startX
                    val deltaY = event.y - startY
                    if (
                        startedAtLeftEdge &&
                        deltaX >= swipeDistance &&
                        kotlin.math.abs(deltaY) < deltaX * 0.75f &&
                        webView.canGoBack()
                    ) {
                        webView.goBack()
                    }
                    startedAtLeftEdge = false
                }
                android.view.MotionEvent.ACTION_CANCEL -> startedAtLeftEdge = false
            }
            false
        }
    }

    private fun updateSystemBarsFromWebsiteTheme() {
        binding.webView.evaluateJavascript(
            """
                (() => {
                    const meta = document.querySelector('meta[name="theme-color"]');
                    if (!meta || !meta.content.trim()) return null;
                    const probe = document.createElement('span');
                    probe.style.color = meta.content.trim();
                    if (!probe.style.color) return null;
                    document.documentElement.appendChild(probe);
                    const channels = getComputedStyle(probe).color.match(/[\d.]+/g);
                    probe.remove();
                    if (!channels || channels.length < 3) return null;
                    return (parseInt(channels[0]) << 16) |
                        (parseInt(channels[1]) << 8) |
                        parseInt(channels[2]);
                })()
            """.trimIndent()
        ) { result ->
            val rgb = result?.toIntOrNull() ?: return@evaluateJavascript
            val themeColor = Color.rgb(
                (rgb shr 16) and 0xFF,
                (rgb shr 8) and 0xFF,
                rgb and 0xFF
            )
            applySystemBarColor(themeColor)
        }
    }

    private fun applySystemBarColor(color: Int) {
        systemBarColor = color
        window.statusBarColor = color
        window.navigationBarColor = color
        window.decorView.setBackgroundColor(color)
        binding.rootContainer.setBackgroundColor(color)
        binding.contentContainer.setBackgroundColor(color)
        binding.swipeRefresh.setBackgroundColor(color)
        binding.webView.setBackgroundColor(color)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        val useDarkIcons = ColorUtils.calculateLuminance(color) > 0.5
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = useDarkIcons
            isAppearanceLightNavigationBars = useDarkIcons
        }
    }

    private fun loadSite(fresh: Boolean, reloadCurrent: Boolean = false) {
        updateCacheMode()
        val targetUrl = if (reloadCurrent && !binding.webView.url.isNullOrBlank()) {
            binding.webView.url!!
        } else {
            BuildConfig.APP_URL
        }

        if (fresh && isOnline()) {
            binding.webView.clearCache(false)
            binding.webView.loadUrl(targetUrl, noCacheHeaders)
        } else {
            binding.webView.loadUrl(targetUrl)
        }
    }

    private fun updateCacheMode() {
        binding.webView.settings.cacheMode = if (isOnline()) {
            WebSettings.LOAD_NO_CACHE
        } else {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
    }

    private fun isOnline(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun isHostAllowedInApp(host: String): Boolean =
        allowedInAppHosts.any { allowed -> host == allowed || host.endsWith(".$allowed") }

    private fun exitFullscreenVideo() {
        val videoView = customVideoView ?: return
        binding.fullscreenContainer.removeView(videoView)
        binding.fullscreenContainer.visibility = View.GONE
        binding.contentContainer.visibility = View.VISIBLE
        binding.swipeRefresh.isEnabled = true

        customVideoView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null

        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = previousOrientation
        setImmersiveSystemBars(hidden = false)
        ViewCompat.requestApplyInsets(binding.contentContainer)
    }

    private fun setImmersiveSystemBars(hidden: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hidden) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            applySystemBarColor(systemBarColor)
        }
    }

    private fun handleIntentUri(rawUri: String): Boolean {
        return try {
            val intent = Intent.parseUri(rawUri, Intent.URI_INTENT_SCHEME)
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
                true
            } else {
                val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                if (!fallbackUrl.isNullOrBlank()) {
                    binding.webView.loadUrl(fallbackUrl)
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun openExternalUri(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.no_external_app), Toast.LENGTH_SHORT).show()
        }
    }

    private fun enqueueDownload(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimetype: String
    ) {
        val uri = Uri.parse(url)
        if (uri.scheme != "http" && uri.scheme != "https") {
            openExternalUri(uri)
            return
        }

        try {
            val guessedName = URLUtil.guessFileName(url, contentDisposition, mimetype)
            val safeName = guessedName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimetype)
            val finalName = if (safeName.contains('.') || extension.isNullOrBlank()) {
                safeName
            } else {
                "$safeName.$extension"
            }

            val request = DownloadManager.Request(uri).apply {
                setMimeType(mimetype)
                addRequestHeader("User-Agent", userAgent)
                CookieManager.getInstance().getCookie(url)?.let { cookie ->
                    addRequestHeader("Cookie", cookie)
                }
                setTitle(finalName)
                setDescription(getString(R.string.download_in_progress))
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, finalName)
            }

            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, getString(R.string.download_started), Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            openExternalUri(uri)
        }
    }

    private fun parseFileChooserResult(data: Intent?): Array<Uri>? {
        if (data == null) return null
        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            return Array(clipData.itemCount) { index -> clipData.getItemAt(index).uri }
        }
        val singleUri = data.data
        return if (singleUri != null) arrayOf(singleUri) else null
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun registerNetworkCallback() {
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
        } catch (_: Exception) {
            // Safe fallback if system restricts callbacks
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        binding.webView.onResume()
        updateCacheMode()
    }

    override fun onPause() {
        binding.webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
            // Ignore if not registered
        }
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        pendingWebPermissionRequest?.deny()
        pendingWebPermissionRequest = null
        binding.webView.apply {
            stopLoading()
            destroy()
        }
        super.onDestroy()
    }

    private companion object {
        const val NOTIFICATION_CHANNEL_ID = "cinejamox_updates"
        const val NOTIFICATION_PREFERENCES = "cinejamox_native_notifications"
        const val KEY_WEBSITE_VERSION = "website_version"
        const val NOTIFICATION_ID_UPDATE = 1
        const val NOTIFICATION_ID_MAINTENANCE = 2
    }
}
