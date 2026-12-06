package com.entprep.offline

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object MainShellDest : NavKey

@Serializable
data class QuestionDetailDest(
  val questionId: String,
  val filterSubject: String = "ALL",
  val filterChapter: String = "ALL",
) : NavKey

@Serializable
data class QuizSetupDest(
  val initialMode: String = "PRACTICE",
  val preselectedSubject: String = "ALL",
  val preselectedFilter: String = "ALL",
) : NavKey

@Serializable
data class ActiveQuizDest(
  val sessionId: String,
) : NavKey

@Serializable
data class SessionReviewDest(
  val sessionId: String,
) : NavKey

@Serializable data object BookmarksDest : NavKey

@Serializable data object IncorrectBankDest : NavKey

@Serializable data object VaultHubDest : NavKey

@Serializable
data class VaultAssetDest(
  val assetId: String,
  val assetType: String,
  val title: String,
) : NavKey
