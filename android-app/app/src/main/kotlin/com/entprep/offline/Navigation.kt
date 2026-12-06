package com.entprep.offline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.entprep.offline.data.repository.EntRepository
import com.entprep.offline.ui.screens.analytics.AnalyticsScreen
import com.entprep.offline.ui.screens.browse.BrowseScreen
import com.entprep.offline.ui.screens.browse.QuestionDetailScreen
import com.entprep.offline.ui.screens.home.HomeScreen
import com.entprep.offline.ui.screens.quiz.ActiveQuizScreen
import com.entprep.offline.ui.screens.quiz.QuizHubScreen
import com.entprep.offline.ui.screens.quiz.QuizSetupScreen
import com.entprep.offline.ui.screens.quiz.SessionReviewScreen
import com.entprep.offline.ui.screens.review.BookmarksScreen
import com.entprep.offline.ui.screens.review.IncorrectBankScreen
import com.entprep.offline.ui.screens.settings.SettingsScreen
import com.entprep.offline.ui.screens.vault.ProtectedAssetViewerScreen
import com.entprep.offline.ui.screens.vault.StudyVaultHubScreen

private enum class MainTab(val label: String, val icon: ImageVector) {
  HOME("Home", Icons.Filled.Home),
  BROWSE("Browse", Icons.AutoMirrored.Filled.MenuBook),
  QUIZZES("Quizzes", Icons.Filled.Quiz),
  ANALYTICS("Analytics", Icons.Filled.Analytics),
  SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
fun MainNavigation(repository: EntRepository) {
  val backStack = rememberNavBackStack(MainShellDest)
  var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
  var browseInitialSubject by rememberSaveable { mutableStateOf("ALL") }

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider = entryProvider {
      entry<MainShellDest> {
        Scaffold(
          bottomBar = {
            NavigationBar {
              MainTab.entries.forEach { tab ->
                NavigationBarItem(
                  selected = currentTab == tab,
                  onClick = { currentTab = tab },
                  icon = { Icon(tab.icon, contentDescription = tab.label) },
                  label = { Text(tab.label) },
                )
              }
            }
          },
        ) { innerPadding ->
          Box(modifier = Modifier.padding(innerPadding)) {
            when (currentTab) {
              MainTab.HOME -> HomeScreen(
                repository = repository,
                onOpenBrowseSubject = { subject ->
                  browseInitialSubject = subject
                  currentTab = MainTab.BROWSE
                },
                onStartQuizSetup = { mode, subject, filter ->
                  backStack.add(QuizSetupDest(mode, subject, filter))
                },
                onResumeSession = { sessionId ->
                  backStack.add(ActiveQuizDest(sessionId))
                },
                onOpenBookmarks = {
                  backStack.add(BookmarksDest)
                },
                onOpenIncorrectBank = {
                  backStack.add(IncorrectBankDest)
                },
                onOpenVault = {
                  backStack.add(VaultHubDest)
                },
              )

              MainTab.BROWSE -> BrowseScreen(
                repository = repository,
                initialSubject = browseInitialSubject,
                onOpenQuestion = { questionId, subject, chapter ->
                  backStack.add(QuestionDetailDest(questionId, subject, chapter))
                },
                onPracticeFiltered = { subject, _, filterMode ->
                  backStack.add(QuizSetupDest("PRACTICE", subject, filterMode))
                },
              )

              MainTab.QUIZZES -> QuizHubScreen(
                repository = repository,
                onOpenSetup = { mode, subject, filter ->
                  backStack.add(QuizSetupDest(mode, subject, filter))
                },
                onOpenActiveSession = { sessionId ->
                  backStack.add(ActiveQuizDest(sessionId))
                },
                onOpenSessionReview = { sessionId ->
                  backStack.add(SessionReviewDest(sessionId))
                },
              )

              MainTab.ANALYTICS -> AnalyticsScreen(
                repository = repository,
                onOpenSessionReview = { sessionId ->
                  backStack.add(SessionReviewDest(sessionId))
                },
                onOpenActiveSession = { sessionId ->
                  backStack.add(ActiveQuizDest(sessionId))
                },
              )

              MainTab.SETTINGS -> SettingsScreen(repository = repository)
            }
          }
        }
      }

      entry<QuestionDetailDest> { dest ->
        QuestionDetailScreen(
          repository = repository,
          questionId = dest.questionId,
          filterSubject = dest.filterSubject,
          filterChapter = dest.filterChapter,
          onBack = { backStack.removeLastOrNull() },
          onNavigateToQuestion = { nextId ->
            backStack.removeLastOrNull()
            backStack.add(QuestionDetailDest(nextId, dest.filterSubject, dest.filterChapter))
          },
        )
      }

      entry<QuizSetupDest> { dest ->
        QuizSetupScreen(
          repository = repository,
          initialMode = dest.initialMode,
          preselectedSubject = dest.preselectedSubject,
          preselectedFilter = dest.preselectedFilter,
          onBack = { backStack.removeLastOrNull() },
          onSessionStarted = { sessionId ->
            backStack.removeLastOrNull()
            backStack.add(ActiveQuizDest(sessionId))
          },
        )
      }

      entry<ActiveQuizDest> { dest ->
        ActiveQuizScreen(
          repository = repository,
          sessionId = dest.sessionId,
          onExitToHub = { backStack.removeLastOrNull() },
          onSessionCompleted = { sessionId ->
            backStack.removeLastOrNull()
            backStack.add(SessionReviewDest(sessionId))
          },
        )
      }

      entry<SessionReviewDest> { dest ->
        SessionReviewScreen(
          repository = repository,
          sessionId = dest.sessionId,
          onBack = { backStack.removeLastOrNull() },
          onStartRetakeIncorrect = { newSessionId ->
            backStack.removeLastOrNull()
            backStack.add(ActiveQuizDest(newSessionId))
          },
        )
      }

      entry<BookmarksDest> {
        BookmarksScreen(
          repository = repository,
          onBack = { backStack.removeLastOrNull() },
          onOpenQuestion = { questionId, subject ->
            backStack.add(QuestionDetailDest(questionId, subject, "ALL"))
          },
          onStartBookmarkQuiz = { sessionId ->
            backStack.removeLastOrNull()
            backStack.add(ActiveQuizDest(sessionId))
          },
        )
      }

      entry<IncorrectBankDest> {
        IncorrectBankScreen(
          repository = repository,
          onBack = { backStack.removeLastOrNull() },
          onOpenQuestion = { questionId, subject ->
            backStack.add(QuestionDetailDest(questionId, subject, "ALL"))
          },
          onStartIncorrectQuiz = { sessionId ->
            backStack.removeLastOrNull()
            backStack.add(ActiveQuizDest(sessionId))
          },
        )
      }

      entry<VaultHubDest> {
        StudyVaultHubScreen(
          drmManager = repository.drmManager,
          onBack = { backStack.removeLastOrNull() },
          onOpenAsset = { assetId, assetType, title ->
            backStack.add(VaultAssetDest(assetId, assetType, title))
          },
        )
      }

      entry<VaultAssetDest> { dest ->
        ProtectedAssetViewerScreen(
          repository = repository,
          assetId = dest.assetId,
          assetType = dest.assetType,
          title = dest.title,
          onBack = { backStack.removeLastOrNull() },
          onLaunchQuizSession = { sessionId ->
            backStack.removeLastOrNull()
            backStack.add(ActiveQuizDest(sessionId))
          },
        )
      }
    },
  )
}
