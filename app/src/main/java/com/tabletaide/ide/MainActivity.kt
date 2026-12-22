package com.tabletaide.ide

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.tabletaide.ide.data.GitHubOAuthConfig
import com.tabletaide.ide.ui.AppLaunchSurface
import com.tabletaide.ide.ui.IdeViewModel
import com.tabletaide.ide.ui.StartupGatewayScreen
import com.tabletaide.ide.ui.TabletIdeScreen
import com.tabletaide.ide.ui.theme.KineticTheme
import com.tabletaide.ide.ui.theme.KineticThemeMode
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val ideVm: IdeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispatchOAuthIntent(intent)
        setContent {
            val themeMode by ideVm.themeMode.collectAsState()
            val appLaunchSurface by ideVm.appLaunchSurface.collectAsState()
            val recentWorkspaces by ideVm.recentWorkspaces.collectAsState()
            val status by ideVm.status.collectAsState()
            val cloneUiState by ideVm.cloneUiState.collectAsState()
            val githubOAuthState by ideVm.githubOAuthState.collectAsState()

            LaunchedEffect(themeMode) {
                // Follow the app's theme, not the system's, or the icons vanish into the background.
                val transparent = Color.TRANSPARENT
                val style = if (themeMode == KineticThemeMode.LIGHT) {
                    SystemBarStyle.light(transparent, transparent)
                } else {
                    SystemBarStyle.dark(transparent)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            KineticTheme(mode = themeMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Box(Modifier.safeDrawingPadding()) {
                        when (appLaunchSurface) {
                            AppLaunchSurface.BOOTING -> Box(modifier = Modifier.fillMaxSize())
                            AppLaunchSurface.STARTUP_GATEWAY -> StartupGatewayScreen(
                                recentWorkspaces = recentWorkspaces,
                                statusMessage = status,
                                onStatusShown = ideVm::consumeStatus,
                                cloneUiState = cloneUiState,
                                githubOAuthState = githubOAuthState,
                                checkAllFilesAccess = ideVm::hasAllFilesAccess,
                                onPeekSavedGitAuth = ideVm::peekSavedGitAuth,
                                onClearSavedGitAuth = ideVm::clearSavedGitAuth,
                                onClearCloneFeedback = ideVm::clearCloneFeedback,
                                onOpenWorkspace = ideVm::openWorkspaceRoot,
                                onOpenRecentWorkspace = ideVm::openRecentWorkspace,
                                onCreateStarterProject = ideVm::createStarterProject,
                                onCloneRepository = ideVm::cloneRepository,
                                onBeginGitHubSignIn = ideVm::beginGitHubSignIn,
                                onCompleteGitHubSignIn = ideVm::completeGitHubSignIn,
                                onCancelGitHubSignIn = ideVm::cancelGitHubSignIn,
                                onGitHubSignOut = ideVm::signOutGitHub,
                                onLoadGitHubRepos = ideVm::loadGitHubRepos,
                                onCloneGitHubRepository = ideVm::cloneGitHubRepository,
                                onSaveGitHubOAuthClientId = ideVm::setGitHubOAuthClientId,
                            )
                            AppLaunchSurface.IDE_SHELL -> TabletIdeScreen(ideVm = ideVm)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchOAuthIntent(intent)
    }

    private fun dispatchOAuthIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (!isOAuthCallback(uri)) return
        ideVm.completeGitHubSignIn(uri)
        intent.data = null
    }

    private fun isOAuthCallback(uri: Uri): Boolean =
        uri.scheme == GitHubOAuthConfig.REDIRECT_SCHEME &&
            uri.host == GitHubOAuthConfig.REDIRECT_HOST
}
