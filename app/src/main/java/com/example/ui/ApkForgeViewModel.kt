package com.example.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ApkForgeDatabase
import com.example.data.ApkForgeRepository
import com.example.data.BuildHistoryEntity
import com.example.data.KeystoreEntity
import com.example.engine.AiRepository
import com.example.engine.AiResponse
import com.example.engine.AiTaskMode
import com.example.engine.ApkBuildResult
import com.example.engine.ApkDiffAnalyzer
import com.example.engine.ApkDiffReport
import com.example.engine.ApkEntryInput
import com.example.engine.ApkForgeBuilder
import com.example.engine.ApkInspectionReport
import com.example.engine.ApkInspector
import com.example.engine.ApkSandboxTester
import com.example.engine.ApkSignerEngine
import com.example.engine.AutoFixEngine
import com.example.engine.DependencyEngine
import com.example.engine.PackageCacheEntry
import com.example.engine.PackageEcosystem
import com.example.engine.PackageInstallerEngine
import com.example.engine.ResolvedPackageInfo
import com.example.engine.SandboxSmokeReport
import com.example.engine.BuildConfigOptions
import com.example.engine.BuildLogEntry
import com.example.engine.CloudArtifact
import com.example.engine.CloudAuthConfig
import com.example.engine.CloudBuildConfig
import com.example.engine.CloudBuildEngine
import com.example.engine.CloudBuildStep
import com.example.engine.CloudDownloadResult
import com.example.engine.CloudWorkflowRun
import com.example.engine.CloudWorkflowTemplates
import com.example.engine.CreateKeystoreRequest
import com.example.engine.FileStatus
import com.example.engine.GitHubAccount
import com.example.engine.GitHubRepo
import com.example.engine.HeavyProjectScaffolder
import com.example.engine.LanguageProfile
import com.example.engine.LanguageRegistry
import com.example.engine.ProjectAnalyzer
import com.example.engine.ProjectFileEntry
import com.example.engine.FirebaseAiRepository
import com.example.engine.SampleZipGenerator
import com.example.engine.ScannedProject
import com.example.engine.SecureTokenStore
import com.example.engine.SelfTestReport
import com.example.engine.StudioPreferences
import com.example.engine.StudioSettings
import com.example.engine.AppLanguage
import com.example.engine.AssetGeneratorEngine
import com.example.engine.BuildProfileMetric
import com.example.engine.BuildProfileStore
import com.example.engine.CloudAiAutoFixer
import com.example.engine.CloudBuildWatchService
import com.example.engine.CloudNotificationHelper
import com.example.engine.CrashCheckReport
import com.example.engine.CustomIconSpec
import com.example.engine.DeviceCompatResult
import com.example.engine.DeviceInstallChecker
import com.example.engine.ExtendedCiFramework
import com.example.engine.ExtendedCloudWorkflows
import com.example.engine.GitRepoImporter
import com.example.engine.GradleProjectExporter
import com.example.engine.KeystoreBackupEngine
import com.example.engine.KeystoreEngine
import com.example.engine.ManifestAndEnvEngine
import com.example.engine.ManifestConfigSnapshot
import com.example.engine.OfflineCrashRuleEngine
import com.example.engine.OfflineResourceShrinker
import com.example.engine.OfflineSnippet
import com.example.engine.OfflineSnippetLibrary
import com.example.engine.OfflineVisualLayoutEngine
import com.example.engine.PreBuildLintReport
import com.example.engine.PreBuildLinter
import com.example.engine.ProjectSnapshot
import com.example.engine.ProjectSnapshotStore
import com.example.engine.ProjectType
import com.example.engine.RunnerConfig
import com.example.engine.SavedBuildProfile
import com.example.engine.ToolchainComponentStatus
import com.example.engine.ToolchainManager
import com.example.engine.UnusedResourceReport
import com.example.engine.VisualLayoutNode
import com.example.engine.WebAssetOptimizer
import com.example.engine.WebMinifyReport
import android.util.Base64
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StudioTab(val label: String) {
    FORGE("Forge"),
    FILES("Files"),
    CLOUD("Cloud"),
    KEYS("Keys"),
    TOOLS("Tools"),
}

enum class BuildPreset(val label: String) {
    QUICK_DEBUG("Quick Debug"),
    PLAY_RELEASE("Release Pro"),
    WEB_KIOSK("Web Kiosk"),
    DEV_CONSOLE("Dev Console"),
}

enum class BuildEngineMode(val label: String) {
    OFFLINE("Offline"),
    ONLINE("Online"),
}

data class ApkForgeUiState(
    val activeTab: StudioTab = StudioTab.FORGE,
    val darkTheme: Boolean = true,
    val isScanning: Boolean = false,
    val scannedProject: ScannedProject? = null,
    val config: BuildConfigOptions = BuildConfigOptions(appName = "", packageName = "com.apkforge.app"),
    val selectedKeystoreId: Long? = null,
    val isBuilding: Boolean = false,
    val isResigning: Boolean = false,
    val buildProgress: Float = 0f,
    val buildStageLabel: String = "",
    val buildLogs: List<BuildLogEntry> = emptyList(),
    val lastBuildResult: ApkBuildResult? = null,
    val inspectingApk: Boolean = false,
    val inspectedReport: ApkInspectionReport? = null,
    val editingFile: ProjectFileEntry? = null,
    val userMessage: String? = null,
    val isErrorBanner: Boolean = false,
    val toolchainComponents: List<ToolchainComponentStatus> = emptyList(),
    val isInstallingToolchain: Boolean = false,
    val isRunningSelfTest: Boolean = false,
    val selfTestReport: SelfTestReport? = null,
    val diffBaseReport: ApkInspectionReport? = null,
    val diffTargetReport: ApkInspectionReport? = null,
    val diffReport: ApkDiffReport? = null,
    val isComparingApks: Boolean = false,
    val isOnline: Boolean = false,
    val cloudAuth: CloudAuthConfig = CloudAuthConfig(),
    val cloudAccount: GitHubAccount? = null,
    val cloudRepos: List<GitHubRepo> = emptyList(),
    val isCloudBusy: Boolean = false,
    val cloudPushProgress: Float = 0f,
    val cloudPushStatus: String = "",
    val cloudRuns: List<CloudWorkflowRun> = emptyList(),
    val expandedRunId: Long? = null,
    val runSteps: Map<Long, List<CloudBuildStep>> = emptyMap(),
    val runArtifacts: Map<Long, List<CloudArtifact>> = emptyMap(),
    val runLogs: Map<Long, String> = emptyMap(),
    val loadingLogRunId: Long? = null,
    val cloudBuildConfig: CloudBuildConfig = CloudBuildConfig(),
    val heavyReadiness: HeavyProjectScaffolder.HeavyReadinessReport? = null,
    val buildEngineMode: BuildEngineMode = BuildEngineMode.OFFLINE,
    val lastCloudDownload: CloudDownloadResult? = null,
    val lastCommitSha: String? = null,
    val studioSettings: StudioSettings = StudioSettings(),
    val showCustomSettingsDialog: Boolean = false,
    val showAiDialog: Boolean = false,
    val aiMode: AiTaskMode = AiTaskMode.AUDIT,
    val isAiBusy: Boolean = false,
    val aiResponse: AiResponse? = null,
    val isLiveGeminiEnabled: Boolean = false,
    val isResolvingPackages: Boolean = false,
    val resolvedPackages: List<ResolvedPackageInfo> = emptyList(),
    val packageCacheEntries: List<PackageCacheEntry> = emptyList(),
    val packageCacheBytes: Long = 0L,
    val isRunningSandboxTest: Boolean = false,
    val sandboxReport: SandboxSmokeReport? = null,
    val sandboxPreviewPath: String? = null,
    val cloudBranches: List<String> = emptyList(),
    val isUploadingSecrets: Boolean = false,
    val secretUploadStatus: String = "",
    val customIconSpec: CustomIconSpec = CustomIconSpec(),
    val releaseNotesDraft: String = "- Performance improvements and stability fixes.",
    val selectedCiFramework: ExtendedCiFramework = ExtendedCiFramework.AUTO,
    val runnerConfig: RunnerConfig = RunnerConfig(),
    val isImportingRepo: Boolean = false,
    val isAiAutoFixingRunId: Long? = null,
    val aiFixExplanation: String = "",
    val isAiGeneratingProject: Boolean = false,
    val lintReport: PreBuildLintReport? = null,
    val envDraftText: String = "API_BASE_URL=https://api.example.com\n",
    val savedProfiles: List<SavedBuildProfile> = emptyList(),
    val backgroundWatchEnabled: Boolean = false,
    val showLiveWebPreview: Boolean = false,
    // Offline Pro Suite state
    val autoFallbackOffline: Boolean = true,
    val webMinifyReport: WebMinifyReport? = null,
    val crashCheckReport: CrashCheckReport? = null,
    val unusedResReport: UnusedResourceReport? = null,
    val snapshots: List<ProjectSnapshot> = emptyList(),
    val deviceCompatResult: DeviceCompatResult? = null,
    val buildStageMetrics: List<BuildProfileMetric> = emptyList(),
    val batchQueueTotal: Int = 0,
    val batchQueueDone: Int = 0,
    val batchQueueStatus: String = "",
    val isBatchBuilding: Boolean = false,
    val replOutput: String = "",
)

class ApkForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ApkForgeRepository(
        application.applicationContext,
        ApkForgeDatabase.getInstance(application).dao(),
    )

    val keystores: StateFlow<List<KeystoreEntity>> = repository.keystores.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList(),
    )

    val buildHistory: StateFlow<List<BuildHistoryEntity>> = repository.buildHistory.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList(),
    )

    private val aiRepository: AiRepository = FirebaseAiRepository()

    private val _uiState = MutableStateFlow(ApkForgeUiState(isLiveGeminiEnabled = aiRepository.isLiveGeminiEnabled))
    val uiState: StateFlow<ApkForgeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val savedSettings = withContext(Dispatchers.IO) { StudioPreferences.load(getApplication()) }
            val restoredMode = if (savedSettings.lastBuildEngineMode == "ONLINE") {
                BuildEngineMode.ONLINE
            } else {
                BuildEngineMode.OFFLINE
            }
            _uiState.update {
                it.copy(
                    studioSettings = savedSettings,
                    darkTheme = savedSettings.darkTheme,
                    buildEngineMode = restoredMode,
                    config = savedSettings.toBuildConfigDefaults(
                        existingAppName = it.config.appName,
                        existingPackage = "${savedSettings.defaultPackagePrefix}.app",
                    ),
                )
            }
            val defaultKs = runCatching { repository.ensureDefaultKeystore() }.getOrNull()
            if (defaultKs != null) {
                _uiState.update { it.copy(selectedKeystoreId = defaultKs.id) }
            }
            refreshToolchain()
            refreshPackageCache()
            val online = CloudBuildEngine.isOnline(getApplication())
            val savedAuth = withContext(Dispatchers.IO) { SecureTokenStore.load(getApplication()) }
            val profiles = withContext(Dispatchers.IO) { BuildProfileStore.loadAll(getApplication()) }
            val snaps = withContext(Dispatchers.IO) { ProjectSnapshotStore.listSnapshots(getApplication()) }
            val watchEnabled = CloudBuildWatchService.isScheduled(getApplication())
            _uiState.update {
                it.copy(
                    isOnline = online,
                    cloudAuth = savedAuth,
                    savedProfiles = profiles,
                    snapshots = snaps,
                    backgroundWatchEnabled = watchEnabled,
                )
            }
            if (online && savedAuth.githubToken.isNotBlank()) {
                verifySavedGitHubSession(savedAuth)
            }
        }
    }

    private fun verifySavedGitHubSession(auth: CloudAuthConfig) {
        viewModelScope.launch {
            runCatching {
                val (acct, repos) = withContext(Dispatchers.IO) {
                    val a = CloudBuildEngine.verifyToken(auth.githubToken)
                    val r = runCatching { CloudBuildEngine.listRepos(auth.githubToken) }.getOrDefault(emptyList())
                    a to r
                }
                _uiState.update { st ->
                    val fallbackRepo = repos.firstOrNull {
                        it.owner.equals(auth.selectedOwner, true) && it.name.equals(auth.selectedRepo, true)
                    } ?: repos.firstOrNull()
                    val updatedAuth = if (fallbackRepo != null) {
                        st.cloudAuth.copy(
                            githubUser = acct.login,
                            selectedOwner = fallbackRepo.owner,
                            selectedRepo = fallbackRepo.name,
                            defaultBranch = fallbackRepo.defaultBranch,
                        )
                    } else {
                        st.cloudAuth.copy(githubUser = acct.login)
                    }
                    st.copy(cloudAccount = acct, cloudRepos = repos, cloudAuth = updatedAuth)
                }
                if (_uiState.value.cloudAuth.selectedRepo.isNotBlank()) {
                    refreshCloudBranches()
                    refreshCloudRuns(silent = true)
                }
            }
        }
    }

    fun refreshNetworkStatus() {
        val online = CloudBuildEngine.isOnline(getApplication())
        _uiState.update { it.copy(isOnline = online) }
    }

    fun connectGitHubToken(rawToken: String) {
        val token = rawToken.trim()
        if (token.isBlank()) {
            showMessage("Paste a valid GitHub Personal Access Token.", isError = true)
            return
        }
        if (!CloudBuildEngine.isOnline(getApplication())) {
            _uiState.update { it.copy(isOnline = false) }
            showMessage("Device appears offline. Connect to internet to verify GitHub.", isError = true)
            return
        }
        if (_uiState.value.isCloudBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isOnline = true, isCloudBusy = true, cloudPushStatus = "Verifying GitHub token...")
            }
            try {
                val (acct, repos) = withContext(Dispatchers.IO) {
                    val a = CloudBuildEngine.verifyToken(token)
                    val r = CloudBuildEngine.listRepos(token)
                    a to r
                }
                val prev = _uiState.value.cloudAuth
                val pick = repos.firstOrNull {
                    it.owner.equals(prev.selectedOwner, true) && it.name.equals(prev.selectedRepo, true)
                } ?: repos.firstOrNull()
                val newAuth = CloudAuthConfig(
                    githubToken = token,
                    githubUser = acct.login,
                    selectedOwner = pick?.owner ?: acct.login,
                    selectedRepo = pick?.name.orEmpty(),
                    defaultBranch = pick?.defaultBranch ?: "main",
                )
                withContext(Dispatchers.IO) { SecureTokenStore.save(getApplication(), newAuth) }
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudAuth = newAuth,
                        cloudAccount = acct,
                        cloudRepos = repos,
                        cloudPushStatus = "",
                        userMessage = "Connected GitHub as @${acct.login} (${repos.size} repos found).",
                        isErrorBanner = false,
                    )
                }
                if (newAuth.selectedRepo.isNotBlank()) {
                    refreshCloudRuns(silent = true)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushStatus = "",
                        userMessage = e.message ?: "GitHub token verification failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun disconnectGitHub() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { SecureTokenStore.clear(getApplication()) }
            _uiState.update {
                it.copy(
                    cloudAuth = CloudAuthConfig(),
                    cloudAccount = null,
                    cloudRepos = emptyList(),
                    cloudRuns = emptyList(),
                    expandedRunId = null,
                    runSteps = emptyMap(),
                    runArtifacts = emptyMap(),
                    runLogs = emptyMap(),
                    loadingLogRunId = null,
                    lastCloudDownload = null,
                    lastCommitSha = null,
                    cloudPushProgress = 0f,
                    cloudPushStatus = "",
                    userMessage = "GitHub account disconnected & encrypted token wiped.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun refreshCloudRepos() {
        val token = _uiState.value.cloudAuth.githubToken
        if (token.isBlank()) return
        if (!CloudBuildEngine.isOnline(getApplication())) {
            showMessage("No internet connection.", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isCloudBusy = true, isOnline = true, cloudPushStatus = "Refreshing repositories...") }
            try {
                val repos = withContext(Dispatchers.IO) { CloudBuildEngine.listRepos(token) }
                _uiState.update { st ->
                    val current = st.cloudAuth
                    val validPick = repos.firstOrNull {
                        it.owner.equals(current.selectedOwner, true) && it.name.equals(current.selectedRepo, true)
                    } ?: repos.firstOrNull()
                    val updatedAuth = if (validPick != null) {
                        current.copy(
                            selectedOwner = validPick.owner,
                            selectedRepo = validPick.name,
                            defaultBranch = validPick.defaultBranch,
                        )
                    } else {
                        current
                    }
                    st.copy(
                        isCloudBusy = false,
                        cloudRepos = repos,
                        cloudAuth = updatedAuth,
                        cloudPushStatus = "",
                        userMessage = "Loaded ${repos.size} GitHub repositories.",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushStatus = "",
                        userMessage = e.message ?: "Failed to refresh repos.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun selectCloudRepo(repo: GitHubRepo) {
        viewModelScope.launch {
            val updated = _uiState.value.cloudAuth.copy(
                selectedOwner = repo.owner,
                selectedRepo = repo.name,
                defaultBranch = repo.defaultBranch,
            )
            withContext(Dispatchers.IO) { SecureTokenStore.save(getApplication(), updated) }
            _uiState.update {
                it.copy(
                    cloudAuth = updated,
                    cloudRuns = emptyList(),
                    expandedRunId = null,
                    runSteps = emptyMap(),
                    runArtifacts = emptyMap(),
                )
            }
            refreshCloudBranches()
            refreshCloudRuns(silent = true)
        }
    }

    fun refreshCloudBranches() {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) return
        if (!CloudBuildEngine.isOnline(getApplication())) return
        viewModelScope.launch {
            val branches = withContext(Dispatchers.IO) {
                runCatching {
                    CloudBuildEngine.listBranches(auth.githubToken, auth.selectedOwner, auth.selectedRepo)
                }.getOrDefault(emptyList())
            }
            if (branches.isNotEmpty()) {
                _uiState.update { it.copy(cloudBranches = branches) }
            }
        }
    }

    fun selectCloudBranch(branch: String) {
        val clean = branch.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val updated = _uiState.value.cloudAuth.copy(defaultBranch = clean)
            withContext(Dispatchers.IO) { SecureTokenStore.save(getApplication(), updated) }
            _uiState.update {
                it.copy(
                    cloudAuth = updated,
                    userMessage = "Target branch set to '$clean'.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun exportKeystoreBase64(ks: KeystoreEntity): String? {
        return runCatching {
            val file = File(ks.filePath)
            if (!file.exists()) return null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }.getOrNull()
    }

    fun buildKeystoreSecretsBundle(ks: KeystoreEntity, passwordOverride: String? = null): String? {
        val b64 = exportKeystoreBase64(ks) ?: return null
        val pwd = passwordOverride?.takeIf { it.isNotBlank() }
            ?: KeystoreEngine.decryptSecret(ks.encryptedPassword, ks.passwordIv)
        return buildString {
            appendLine("KEYSTORE_BASE64=$b64")
            appendLine("KEYSTORE_PASSWORD=$pwd")
            appendLine("KEY_ALIAS=${ks.alias}")
            appendLine("KEY_PASSWORD=$pwd")
        }
    }

    fun uploadKeystoreSecretsToGitHub(ks: KeystoreEntity, passwordOverride: String? = null) {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) {
            showMessage("Connect GitHub & select a target repo in the Cloud tab first.", isError = true)
            return
        }
        if (!CloudBuildEngine.isOnline(getApplication())) {
            showMessage("Internet connection required to upload secrets.", isError = true)
            return
        }
        if (_uiState.value.isUploadingSecrets) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isUploadingSecrets = true, secretUploadStatus = "Encrypting & uploading secrets to ${auth.selectedOwner}/${auth.selectedRepo}...")
            }
            try {
                withContext(Dispatchers.IO) {
                    val file = File(ks.filePath)
                    require(file.exists()) { "Keystore file not found on disk." }
                    val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                    val pwd = passwordOverride?.takeIf { it.isNotBlank() }
                        ?: KeystoreEngine.decryptSecret(ks.encryptedPassword, ks.passwordIv)
                    require(pwd.isNotBlank()) { "Could not decrypt keystore password. Enter it manually in the dialog." }
                    val pubKey = CloudBuildEngine.getRepoSecretsPublicKey(auth.githubToken, auth.selectedOwner, auth.selectedRepo)
                    val pairs = listOf(
                        "KEYSTORE_BASE64" to b64,
                        "KEYSTORE_PASSWORD" to pwd,
                        "KEY_ALIAS" to ks.alias,
                        "KEY_PASSWORD" to pwd,
                    )
                    pairs.forEachIndexed { idx, (name, value) ->
                        _uiState.update { st ->
                            st.copy(secretUploadStatus = "Uploading ($idx/${pairs.size}): $name...")
                        }
                        CloudBuildEngine.uploadRepoSecret(
                            token = auth.githubToken,
                            owner = auth.selectedOwner,
                            repo = auth.selectedRepo,
                            secretName = name,
                            secretValue = value,
                            cachedPublicKey = pubKey,
                        )
                    }
                }
                _uiState.update {
                    it.copy(
                        isUploadingSecrets = false,
                        secretUploadStatus = "Uploaded 4 encrypted signing secrets to ${auth.selectedOwner}/${auth.selectedRepo}!",
                        userMessage = "Keystore secrets encrypted & uploaded to GitHub Actions!",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isUploadingSecrets = false,
                        secretUploadStatus = "Upload failed: ${e.message}",
                        userMessage = e.message ?: "Secret upload failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    suspend fun saveCloudRunLogFile(runId: Long, runNumber: Int): File? {
        val text = _uiState.value.runLogs[runId] ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { CloudBuildEngine.saveLogToFile(getApplication(), runNumber, text) }.getOrNull()
        }
    }

    fun compareOfflineVsOnlineApks() {
        val offlinePath = _uiState.value.lastBuildResult?.apkPath
            ?: buildHistory.value.firstOrNull { !it.sourceZipName.contains("Cloud CI", ignoreCase = true) && File(it.apkPath).exists() }?.apkPath
        val onlineFile = _uiState.value.lastCloudDownload?.takeIf { it.isApk && it.file.exists() }?.file
            ?: buildHistory.value.firstOrNull { it.sourceZipName.contains("Cloud CI", ignoreCase = true) && File(it.apkPath).exists() }?.let { File(it.apkPath) }

        if (offlinePath.isNullOrBlank() || !File(offlinePath).exists()) {
            showMessage("Build an Offline APK first to compare side-by-side.", isError = true)
            return
        }
        if (onlineFile == null || !onlineFile.exists()) {
            showMessage("Download an Online Cloud APK first to compare side-by-side.", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isComparingApks = true) }
            try {
                val (base, target, diff) = withContext(Dispatchers.IO) {
                    val b = ApkInspector.inspect(File(offlinePath))
                    val t = ApkInspector.inspect(onlineFile)
                    Triple(b, t, ApkDiffAnalyzer.compare(b, t))
                }
                _uiState.update {
                    it.copy(
                        isComparingApks = false,
                        diffBaseReport = base,
                        diffTargetReport = target,
                        diffReport = diff,
                        activeTab = StudioTab.TOOLS,
                        userMessage = "Loaded Offline vs Online APK comparison!",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isComparingApks = false,
                        userMessage = e.message ?: "Comparison failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun createCloudRepo(repoName: String, isPrivate: Boolean) {
        val token = _uiState.value.cloudAuth.githubToken
        if (token.isBlank()) {
            showMessage("Connect your GitHub token first.", isError = true)
            return
        }
        if (repoName.isBlank()) {
            showMessage("Enter a repository name.", isError = true)
            return
        }
        if (_uiState.value.isCloudBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCloudBusy = true, isOnline = true, cloudPushStatus = "Creating repository '$repoName'...") }
            try {
                val created = withContext(Dispatchers.IO) {
                    CloudBuildEngine.createRepo(token, repoName, isPrivate)
                }
                val updatedAuth = _uiState.value.cloudAuth.copy(
                    selectedOwner = created.owner,
                    selectedRepo = created.name,
                    defaultBranch = created.defaultBranch,
                )
                withContext(Dispatchers.IO) { SecureTokenStore.save(getApplication(), updatedAuth) }
                _uiState.update { st ->
                    st.copy(
                        isCloudBusy = false,
                        cloudAuth = updatedAuth,
                        cloudRepos = (listOf(created) + st.cloudRepos.filterNot { it.fullName == created.fullName }),
                        cloudPushStatus = "",
                        userMessage = "Created repo '${created.fullName}' (${if (created.isPrivate) "Private" else "Public"}).",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushStatus = "",
                        userMessage = e.message ?: "Failed to create repository.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun pushAndBuildInCloud(customWorkflowYaml: String? = null) {
        val state = _uiState.value
        val auth = state.cloudAuth
        val project = state.scannedProject ?: run {
            showMessage("Load a project ZIP on the Forge tab first.", isError = true)
            return
        }
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) {
            showMessage("Connect GitHub and select or create a target repo first.", isError = true)
            return
        }
        if (!CloudBuildEngine.isOnline(getApplication())) {
            _uiState.update { it.copy(isOnline = false) }
            if (state.autoFallbackOffline) {
                setBuildEngineMode(BuildEngineMode.OFFLINE)
                showMessage("No internet — auto-switched to Offline APK engine!", isError = false)
                buildRealApk()
            } else {
                showMessage("Internet connection required for cloud builds.", isError = true)
            }
            return
        }
        if (state.isCloudBusy) return

        val appName = state.config.appName.ifBlank { project.detectedAppName }
        val pkgName = state.config.packageName.ifBlank { project.detectedPackageName }
        val yaml = customWorkflowYaml?.takeIf { it.isNotBlank() } ?: resolveEffectiveWorkflowYaml()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isOnline = true,
                    isCloudBusy = true,
                    cloudPushProgress = 0.03f,
                    cloudPushStatus = "Starting cloud push to ${auth.selectedOwner}/${auth.selectedRepo}...",
                )
            }
            try {
                val sha = withContext(Dispatchers.IO) {
                    CloudBuildEngine.pushProjectAndTriggerBuild(
                        token = auth.githubToken,
                        owner = auth.selectedOwner,
                        repo = auth.selectedRepo,
                        branch = auth.defaultBranch.ifBlank { "main" },
                        project = project,
                        workflowYaml = yaml,
                        commitMessage = "ApkForge Cloud Build: $appName v${state.config.versionName}",
                    ) { pct, msg ->
                        _uiState.update { st ->
                            st.copy(cloudPushProgress = pct.coerceIn(0f, 1f), cloudPushStatus = msg)
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushProgress = 1f,
                        lastCommitSha = sha,
                        cloudPushStatus = "Build triggered on GitHub Actions! Commit ${sha.take(7)}",
                        userMessage = "Cloud build started on ${auth.selectedOwner}/${auth.selectedRepo}!",
                        isErrorBanner = false,
                    )
                }
                refreshCloudRuns(silent = true)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushProgress = 0f,
                        cloudPushStatus = "Failed: ${e.message}",
                        userMessage = e.message ?: "Cloud push failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun refreshCloudRuns(silent: Boolean = false) {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) return
        if (!CloudBuildEngine.isOnline(getApplication())) {
            _uiState.update { it.copy(isOnline = false) }
            if (!silent) showMessage("Device is offline.", isError = true)
            return
        }
        viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(isCloudBusy = true, isOnline = true, cloudPushStatus = "Polling GitHub Actions runs...") }
            }
            try {
                val prevRuns = _uiState.value.cloudRuns.associate { it.id to it.status }
                val runs = withContext(Dispatchers.IO) {
                    CloudBuildEngine.fetchRuns(auth.githubToken, auth.selectedOwner, auth.selectedRepo)
                }
                if (_uiState.value.studioSettings.notifyCloudBuildDone && prevRuns.isNotEmpty()) {
                    val repoFull = "${auth.selectedOwner}/${auth.selectedRepo}"
                    runs.forEach { run ->
                        val oldStatus = prevRuns[run.id]
                        if (oldStatus != null && oldStatus != "completed" && run.status == "completed") {
                            CloudNotificationHelper.notifyBuildFinished(
                                context = getApplication(),
                                runId = run.id,
                                runNumber = run.runNumber,
                                repoFullName = repoFull,
                                conclusion = run.conclusion,
                            )
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudRuns = runs,
                        cloudPushStatus = if (!silent) "" else it.cloudPushStatus,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushStatus = if (!silent) "" else it.cloudPushStatus,
                        userMessage = if (!silent) (e.message ?: "Could not fetch runs.") else it.userMessage,
                        isErrorBanner = if (!silent) true else it.isErrorBanner,
                    )
                }
            }
        }
    }

    fun toggleRunDetails(runId: Long) {
        val current = _uiState.value.expandedRunId
        if (current == runId) {
            _uiState.update { it.copy(expandedRunId = null) }
            return
        }
        _uiState.update { it.copy(expandedRunId = runId) }
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) return
        viewModelScope.launch {
            runCatching {
                val (steps, artifacts) = withContext(Dispatchers.IO) {
                    val s = CloudBuildEngine.fetchRunSteps(auth.githubToken, auth.selectedOwner, auth.selectedRepo, runId)
                    val a = CloudBuildEngine.fetchArtifacts(auth.githubToken, auth.selectedOwner, auth.selectedRepo, runId)
                    s to a
                }
                _uiState.update { st ->
                    st.copy(
                        runSteps = st.runSteps + (runId to steps),
                        runArtifacts = st.runArtifacts + (runId to artifacts),
                    )
                }
            }
        }
    }

    fun downloadCloudArtifact(artifact: CloudArtifact) {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || _uiState.value.isCloudBusy) return
        if (!CloudBuildEngine.isOnline(getApplication())) {
            showMessage("No internet connection.", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(isCloudBusy = true, isOnline = true, cloudPushStatus = "Downloading '${artifact.name}'...")
            }
            try {
                val dl = withContext(Dispatchers.IO) {
                    CloudBuildEngine.downloadAndExtractArtifact(getApplication(), auth.githubToken, artifact)
                }
                if (dl.isApk && dl.report != null) {
                    val rep = dl.report
                    val scheme = buildString {
                        if (rep.hasV1Signature) append("v1")
                        if (rep.hasV1Signature && rep.hasV2Signature) append(" + ")
                        if (rep.hasV2Signature) append("v2")
                    }.ifBlank { "Unsigned" }
                    runCatching {
                        repository.saveBuildRecord(
                            sourceZipName = "${auth.selectedRepo} (Cloud CI)",
                            result = ApkBuildResult(
                                success = true,
                                apkPath = dl.file.absolutePath,
                                repairedZipPath = "",
                                appName = rep.packageName.substringAfterLast('.').replaceFirstChar { c -> c.uppercase() },
                                packageName = rep.packageName,
                                versionName = rep.versionName,
                                versionCode = rep.versionCode,
                                apkSizeBytes = dl.file.length(),
                                durationMs = 0L,
                                keystoreAlias = "GitHub Actions",
                                certSha256 = rep.certSha256,
                                issuesFound = rep.warnings.size,
                                issuesFixed = 0,
                                filesAutoCreated = 0,
                                signatureScheme = scheme,
                                isZipAligned = rep.isZipAligned,
                                logs = emptyList(),
                                buildModeLabel = "GitHub Actions Cloud",
                            ),
                        )
                    }
                }
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushStatus = "",
                        lastCloudDownload = dl,
                        userMessage = dl.message,
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCloudBusy = false,
                        cloudPushStatus = "",
                        userMessage = e.message ?: "Artifact download failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun updateCloudBuildConfig(transform: (CloudBuildConfig) -> CloudBuildConfig) {
        _uiState.update { it.copy(cloudBuildConfig = transform(it.cloudBuildConfig)) }
    }

    fun setBuildEngineMode(mode: BuildEngineMode) {
        val updated = _uiState.value.studioSettings.copy(lastBuildEngineMode = mode.name)
        _uiState.update { it.copy(buildEngineMode = mode, studioSettings = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            StudioPreferences.save(getApplication(), updated)
        }
    }

    fun setAppLanguage(code: String) {
        val lang = AppLanguage.fromCode(code)
        val updated = _uiState.value.studioSettings.copy(appLanguage = lang.code)
        _uiState.update {
            it.copy(
                studioSettings = updated,
                userMessage = "Language set to ${lang.englishName} (${lang.nativeLabel}).",
                isErrorBanner = false,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            StudioPreferences.save(getApplication(), updated)
        }
    }

    fun setNotifyCloudBuildDone(enabled: Boolean) {
        val updated = _uiState.value.studioSettings.copy(notifyCloudBuildDone = enabled)
        _uiState.update { it.copy(studioSettings = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            StudioPreferences.save(getApplication(), updated)
        }
    }

    fun setAutoSwitchOnlineForHeavySdks(enabled: Boolean) {
        val updated = _uiState.value.studioSettings.copy(autoSwitchOnlineForHeavySdks = enabled)
        _uiState.update { it.copy(studioSettings = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            StudioPreferences.save(getApplication(), updated)
        }
    }

    fun updateCustomIconSpec(transform: (CustomIconSpec) -> CustomIconSpec) {
        _uiState.update { it.copy(customIconSpec = transform(it.customIconSpec)) }
    }

    fun generateAndApplyCustomIcon() {
        val spec = _uiState.value.customIconSpec
        viewModelScope.launch {
            try {
                val png = withContext(Dispatchers.Default) {
                    AssetGeneratorEngine.renderIconPng(spec, 512)
                }
                _uiState.update {
                    it.copy(
                        config = it.config.copy(customIconPngBytes = png),
                        userMessage = "Generated & applied 512x512 custom adaptive icon!",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Icon generation failed.", isError = true)
            }
        }
    }

    fun updateReleaseNotesDraft(notes: String) {
        _uiState.update { it.copy(releaseNotesDraft = notes) }
    }

    fun applyHeavyScaffold() {
        val state = _uiState.value
        val project = state.scannedProject ?: run {
            showMessage("Load a project ZIP first on the Forge tab.", isError = true)
            return
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.Default) {
                HeavyProjectScaffolder.scaffoldMissingHostFiles(
                    project = project,
                    appName = state.config.appName.ifBlank { project.detectedAppName },
                    packageName = state.config.packageName.ifBlank { project.detectedPackageName },
                    versionName = state.config.versionName.ifBlank { "1.0.0" },
                    versionCode = state.config.versionCode.coerceAtLeast(1),
                    minSdk = state.config.minSdk,
                    targetSdk = state.config.targetSdk,
                    ndkVersion = state.cloudBuildConfig.ndkVersion,
                    abis = state.cloudBuildConfig.abis,
                )
            }
            val audit = withContext(Dispatchers.Default) {
                HeavyProjectScaffolder.auditProjectReadiness(res.project)
            }
            _uiState.update {
                it.copy(
                    scannedProject = res.project,
                    heavyReadiness = audit,
                    cloudBuildConfig = it.cloudBuildConfig.copy(
                        unityMode = audit.isUnityProject,
                        isMaui = audit.isMauiProject,
                        dotnetVersion = audit.detectedDotnetVersion,
                        goVersion = audit.detectedGoVersion,
                        minSdk = state.config.minSdk,
                        targetSdk = state.config.targetSdk,
                    ),
                    userMessage = res.summary,
                    isErrorBanner = false,
                )
            }
        }
    }

    fun fetchCloudRunLogs(runId: Long) {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) return
        if (!CloudBuildEngine.isOnline(getApplication())) {
            showMessage("No internet connection.", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(loadingLogRunId = runId) }
            try {
                val logText = withContext(Dispatchers.IO) {
                    CloudBuildEngine.fetchRunLogs(auth.githubToken, auth.selectedOwner, auth.selectedRepo, runId)
                }
                _uiState.update {
                    it.copy(
                        loadingLogRunId = null,
                        runLogs = it.runLogs + (runId to logText),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        loadingLogRunId = null,
                        runLogs = it.runLogs + (runId to "Log fetch error: ${e.message}"),
                        userMessage = e.message ?: "Could not fetch run logs.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun cancelCloudRun(runId: Long) {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { CloudBuildEngine.cancelRun(auth.githubToken, auth.selectedOwner, auth.selectedRepo, runId) }
                    .getOrDefault(false)
            }
            showMessage(
                if (ok) "Cancellation requested for run #$runId." else "Could not cancel run #$runId.",
                isError = !ok,
            )
            if (ok) refreshCloudRuns(silent = true)
        }
    }

    fun rerunCloudRun(runId: Long, failedOnly: Boolean = false) {
        val auth = _uiState.value.cloudAuth
        if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    CloudBuildEngine.rerunWorkflow(auth.githubToken, auth.selectedOwner, auth.selectedRepo, runId, failedOnly)
                }.getOrDefault(false)
            }
            showMessage(
                if (ok) {
                    if (failedOnly) "Re-running failed jobs..." else "Workflow re-run triggered!"
                } else {
                    "Could not trigger re-run."
                },
                isError = !ok,
            )
            if (ok) refreshCloudRuns(silent = true)
        }
    }

    fun refreshToolchain() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { ToolchainManager.inspectAll(getApplication()) }.getOrDefault(emptyList())
            }
            _uiState.update { it.copy(toolchainComponents = list) }
        }
    }

    fun installOrRepairToolchain() {
        if (_uiState.value.isInstallingToolchain) return
        viewModelScope.launch {
            _uiState.update { it.copy(isInstallingToolchain = true) }
            try {
                val (count, updated) = withContext(Dispatchers.IO) {
                    ToolchainManager.installOrRepairAll(getApplication())
                }
                _uiState.update {
                    it.copy(
                        isInstallingToolchain = false,
                        toolchainComponents = updated,
                        userMessage = if (count > 0) {
                            "Installed & verified $count offline tool pack(s)!"
                        } else {
                            "All offline tools already installed & SHA-256 verified."
                        },
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInstallingToolchain = false,
                        userMessage = e.message ?: "Failed to install offline tools.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun runToolchainSelfTest() {
        if (_uiState.value.isRunningSelfTest) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningSelfTest = true, selfTestReport = null) }
            val report = withContext(Dispatchers.Default) {
                ToolchainManager.runPipelineSelfTest(getApplication())
            }
            val updatedTools = withContext(Dispatchers.IO) {
                runCatching { ToolchainManager.inspectAll(getApplication()) }.getOrDefault(_uiState.value.toolchainComponents)
            }
            _uiState.update {
                it.copy(
                    isRunningSelfTest = false,
                    selfTestReport = report,
                    toolchainComponents = updatedTools,
                    userMessage = report.summary,
                    isErrorBanner = !report.passed,
                )
            }
        }
    }

    fun selectTab(tab: StudioTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleTheme() {
        val nextDark = !_uiState.value.darkTheme
        val updatedSettings = _uiState.value.studioSettings.copy(darkTheme = nextDark)
        _uiState.update { it.copy(darkTheme = nextDark, studioSettings = updatedSettings) }
        viewModelScope.launch(Dispatchers.IO) {
            StudioPreferences.save(getApplication(), updatedSettings)
        }
    }

    fun openCustomSettings() {
        _uiState.update { it.copy(showCustomSettingsDialog = true) }
    }

    fun closeCustomSettings() {
        _uiState.update { it.copy(showCustomSettingsDialog = false) }
    }

    fun saveStudioSettings(settings: StudioSettings, applyToCurrent: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { StudioPreferences.save(getApplication(), settings) }
            _uiState.update { st ->
                val newConfig = if (applyToCurrent) {
                    settings.toBuildConfigDefaults(
                        existingAppName = st.config.appName,
                        existingPackage = st.config.packageName.ifBlank { "${settings.defaultPackagePrefix}.app" },
                    ).copy(
                        versionCode = st.config.versionCode,
                        customIconPngBytes = st.config.customIconPngBytes,
                    )
                } else {
                    st.config
                }
                st.copy(
                    studioSettings = settings,
                    darkTheme = settings.darkTheme,
                    config = newConfig,
                    showCustomSettingsDialog = false,
                    userMessage = if (applyToCurrent) {
                        "Custom settings saved & applied to active project!"
                    } else {
                        "Custom default settings saved!"
                    },
                    isErrorBanner = false,
                )
            }
        }
    }

    fun resetStudioSettings() {
        viewModelScope.launch {
            val defaults = withContext(Dispatchers.IO) { StudioPreferences.reset(getApplication()) }
            _uiState.update {
                it.copy(
                    studioSettings = defaults,
                    darkTheme = defaults.darkTheme,
                    userMessage = "All custom settings reset to defaults.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun importStudioSettingsJson(rawJson: String) {
        viewModelScope.launch {
            val parsed = StudioSettings.fromJson(rawJson)
            withContext(Dispatchers.IO) { StudioPreferences.save(getApplication(), parsed) }
            _uiState.update {
                it.copy(
                    studioSettings = parsed,
                    darkTheme = parsed.darkTheme,
                    userMessage = "Imported custom settings JSON!",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun openAiAssistant(mode: AiTaskMode = _uiState.value.aiMode) {
        _uiState.update { it.copy(showAiDialog = true, aiMode = mode) }
    }

    fun closeAiAssistant() {
        _uiState.update { it.copy(showAiDialog = false) }
    }

    fun setAiMode(mode: AiTaskMode) {
        _uiState.update { it.copy(aiMode = mode, aiResponse = null) }
    }

    fun runAiTask(prompt: String) {
        if (_uiState.value.isAiBusy) return
        val mode = _uiState.value.aiMode
        val project = _uiState.value.scannedProject
        val settings = _uiState.value.studioSettings
        viewModelScope.launch {
            _uiState.update { it.copy(isAiBusy = true, aiResponse = null) }
            try {
                val res = aiRepository.runTask(
                    mode = mode,
                    prompt = prompt,
                    project = project,
                    settings = settings,
                    onStreamChunk = { partial ->
                        _uiState.update { it.copy(aiResponse = partial) }
                    },
                )
                _uiState.update { it.copy(isAiBusy = false, aiResponse = res) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _uiState.update { it.copy(isAiBusy = false) }
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ApkForgeViewModel", "Live AI task failed", e)
                val errMsg = e.localizedMessage ?: "Live Gemini request failed."
                _uiState.update {
                    it.copy(
                        isAiBusy = false,
                        aiResponse = AiResponse(
                            title = "Gemini Request Error",
                            body = errMsg,
                            isPlaceholder = false,
                            notice = "error",
                        ),
                        userMessage = errMsg,
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(userMessage = null, isErrorBanner = false) }
    }

    fun showMessage(msg: String, isError: Boolean = false) {
        _uiState.update { it.copy(userMessage = msg, isErrorBanner = isError) }
    }

    fun selectKeystore(id: Long) {
        _uiState.update { it.copy(selectedKeystoreId = id) }
    }

    fun updateConfig(transform: (BuildConfigOptions) -> BuildConfigOptions) {
        _uiState.update { it.copy(config = transform(it.config)) }
    }

    fun bumpVersionCode() {
        _uiState.update {
            val next = (it.config.versionCode + 1).coerceAtLeast(1)
            it.copy(
                config = it.config.copy(versionCode = next),
                userMessage = "Version code bumped to $next.",
                isErrorBanner = false,
            )
        }
    }

    fun clearWorkspace() {
        _uiState.update {
            it.copy(
                scannedProject = null,
                heavyReadiness = null,
                lastBuildResult = null,
                buildLogs = emptyList(),
                buildProgress = 0f,
                buildStageLabel = "",
                editingFile = null,
                userMessage = "Workspace cleared.",
                isErrorBanner = false,
            )
        }
    }

    fun loadZipFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            try {
                val (fileName, bytes) = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val name = queryDisplayName(uri) ?: "project.zip"
                    val data = cr.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not open selected ZIP file.")
                    name to data
                }
                processZipBytes(fileName, bytes)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        userMessage = e.message ?: "Failed to read ZIP file.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun loadSampleWebApp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createSampleWebAppZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleBrokenAndroid() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createBrokenAndroidProjectZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSamplePython() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createPythonSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleTypeScript() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createTypeScriptSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleNativeJava() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createNativeJavaSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleKotlin() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createKotlinSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleRust() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createRustSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleFlutter() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createFlutterSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleCpp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createCppSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleGo() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createGoSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    fun loadSampleCSharp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) { SampleZipGenerator.createCSharpSampleZip() }
            processZipBytes(name, bytes)
        }
    }

    /**
     * Generates a starter ZIP for ANY language in LanguageRegistry (109+ languages),
     * auto-scans & auto-fixes missing files, and optionally builds a real signed APK in 1 tap.
     */
    fun forgeLanguageSample(profile: LanguageProfile, autoBuild: Boolean = true) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeTab = StudioTab.FORGE,
                    isScanning = true,
                    lastBuildResult = null,
                    buildLogs = emptyList(),
                )
            }
            val (name, bytes) = withContext(Dispatchers.Default) {
                SampleZipGenerator.createZipForLanguage(profile)
            }
            processZipBytes(name, bytes)
            if (autoBuild && _uiState.value.scannedProject != null) {
                buildRealApk()
            }
        }
    }

    fun activeLanguageProfile(): LanguageProfile? {
        val project = _uiState.value.scannedProject ?: return null
        val lowPriority = setOf("Docs/Data", "Config", "Markup")
        val primary = LanguageRegistry.findByName(project.primaryLanguage)
        if (primary != null && primary.category !in lowPriority) return primary
        for (file in project.files) {
            val found = LanguageRegistry.findByExtension(file.extension)
            if (found != null && found.category !in lowPriority) return found
        }
        return primary ?: project.files.firstNotNullOfOrNull { LanguageRegistry.findByExtension(it.extension) }
    }

    /**
     * One-tap RSA-2048 PKCS#12 keystore generator tailored to the active project's language profile.
     */
    fun generateKeystoreForActiveProject() {
        viewModelScope.launch {
            try {
                val profile = activeLanguageProfile()
                val rawAlias = profile?.keystoreAlias ?: "apkforge_key"
                val uniqueSuffix = UUID.randomUUID().toString().take(4).lowercase()
                val alias = "${rawAlias.take(15)}_$uniqueSuffix"
                val label = if (profile != null) {
                    "${profile.name} Signing Key"
                } else {
                    "ApkForge Auto Key"
                }
                val ou = profile?.signingOu ?: "ApkForge Engineering"
                val pwd = "apk_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                val created = repository.createKeystore(
                    CreateKeystoreRequest(
                        label = label,
                        alias = alias,
                        password = pwd,
                        commonName = profile?.name?.let { "$it Developer" } ?: "ApkForge Developer",
                        orgUnit = ou,
                        org = "ApkForge Studio",
                        locality = "Local",
                        state = "Dev",
                        country = "US",
                        validityYears = 25,
                        keySizeBits = 2048,
                    )
                )
                _uiState.update {
                    it.copy(
                        selectedKeystoreId = created.id,
                        userMessage = "Auto-generated RSA-2048 keystore '${created.alias}' for ${profile?.name ?: "Active Project"}.",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Auto-keystore generation failed.", isError = true)
            }
        }
    }

    /**
     * TRUE ONE-CLICK EXPRESS MODE: Picks ZIP -> Auto-Scans -> Auto-Fixes -> Generates Missing ->
     * Signs with active/auto RSA-2048 Keystore -> Builds Real Installable APK in one action!
     */
    fun oneClickZipToApk(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList())
            }
            try {
                val (fileName, bytes) = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val name = queryDisplayName(uri) ?: "project.zip"
                    val data = cr.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not open selected ZIP file.")
                    name to data
                }
                processZipBytes(fileName, bytes)
                if (_uiState.value.scannedProject != null) {
                    buildRealApk()
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        userMessage = e.message ?: "One-click build failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun applyBuildPreset(preset: BuildPreset) {
        _uiState.update { st ->
            val updated = when (preset) {
                BuildPreset.QUICK_DEBUG -> st.config.copy(
                    autoFixEnabled = true,
                    showSplash = true,
                    debugConsole = true,
                    fullscreen = false,
                    orientation = "auto",
                    confirmExit = false,
                )
                BuildPreset.PLAY_RELEASE -> st.config.copy(
                    autoFixEnabled = true,
                    showSplash = true,
                    debugConsole = false,
                    fullscreen = false,
                    orientation = "portrait",
                    confirmExit = true,
                    minSdk = 24,
                    targetSdk = 35,
                )
                BuildPreset.WEB_KIOSK -> st.config.copy(
                    autoFixEnabled = true,
                    showSplash = false,
                    debugConsole = false,
                    fullscreen = true,
                    allowZoom = false,
                    orientation = "auto",
                    confirmExit = true,
                )
                BuildPreset.DEV_CONSOLE -> st.config.copy(
                    autoFixEnabled = true,
                    showSplash = false,
                    debugConsole = true,
                    fullscreen = false,
                    orientation = "auto",
                    enableJs = true,
                    enableDomStorage = true,
                )
            }
            st.copy(config = updated, userMessage = "Applied '${preset.label}' build preset.", isErrorBanner = false)
        }
    }

    private suspend fun processZipBytes(fileName: String, bytes: ByteArray) {
        try {
            val prefs = _uiState.value.studioSettings
            val analyzed = withContext(Dispatchers.Default) {
                val raw = ProjectAnalyzer.analyzeZipBytes(fileName, bytes)
                // Immediately run AutoFix scan so user sees every missing file & fix before building!
                AutoFixEngine.inspectAndRepair(
                    project = raw,
                    appName = raw.detectedAppName,
                    packageName = raw.detectedPackageName,
                    versionName = raw.detectedVersionName.ifBlank { prefs.defaultVersionName },
                    versionCode = 1,
                    minSdk = prefs.defaultMinSdk,
                    targetSdk = prefs.defaultTargetSdk,
                    customGradleJvmArgs = prefs.customGradleJvmArgs,
                    customProguardRules = prefs.customProguardRules,
                )
            }
            val audit = withContext(Dispatchers.Default) {
                HeavyProjectScaffolder.auditProjectReadiness(analyzed)
            }
            val isHeavySdk = analyzed.projectType in setOf(
                ProjectType.FLUTTER,
                ProjectType.RUST,
                ProjectType.C_CPP,
                ProjectType.GO_LANG,
                ProjectType.CSHARP_UNITY,
                ProjectType.PYTHON,
                ProjectType.ANDROID_PROJECT,
            )
            val autoSwitched = prefs.autoSwitchOnlineForHeavySdks && isHeavySdk
            val targetMode = if (autoSwitched) {
                BuildEngineMode.ONLINE
            } else {
                if (prefs.lastBuildEngineMode == "ONLINE") BuildEngineMode.ONLINE else BuildEngineMode.OFFLINE
            }
            _uiState.update { state ->
                state.copy(
                    isScanning = false,
                    scannedProject = analyzed,
                    heavyReadiness = audit,
                    buildEngineMode = targetMode,
                    cloudBuildConfig = state.cloudBuildConfig.copy(
                        unityMode = audit.isUnityProject,
                        isMaui = audit.isMauiProject,
                        dotnetVersion = audit.detectedDotnetVersion,
                        goVersion = audit.detectedGoVersion,
                        minSdk = prefs.defaultMinSdk,
                        targetSdk = prefs.defaultTargetSdk,
                    ),
                    config = state.config.copy(
                        appName = analyzed.detectedAppName,
                        packageName = analyzed.detectedPackageName,
                        versionName = analyzed.detectedVersionName.ifBlank { prefs.defaultVersionName },
                        versionCode = 1,
                        minSdk = prefs.defaultMinSdk,
                        targetSdk = prefs.defaultTargetSdk,
                    ),
                    userMessage = buildString {
                        append("Loaded '$fileName' · ${analyzed.autoCreatedCount} files generated, ${analyzed.autoFixedCount} auto-fixed.")
                        if (autoSwitched) append(" Auto-switched to Online mode for ${analyzed.projectType.label}.")
                    },
                    isErrorBanner = false,
                )
            }
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isScanning = false,
                    userMessage = e.message ?: "ZIP analysis failed.",
                    isErrorBanner = true,
                )
            }
        }
    }

    fun rerunAutoFix() {
        val proj = _uiState.value.scannedProject ?: return
        val cfg = _uiState.value.config
        val prefs = _uiState.value.studioSettings
        viewModelScope.launch {
            val repaired = withContext(Dispatchers.Default) {
                AutoFixEngine.inspectAndRepair(
                    project = proj,
                    appName = cfg.appName.ifBlank { proj.detectedAppName },
                    packageName = cfg.packageName.ifBlank { proj.detectedPackageName },
                    versionName = cfg.versionName.ifBlank { prefs.defaultVersionName },
                    versionCode = cfg.versionCode,
                    minSdk = cfg.minSdk,
                    targetSdk = cfg.targetSdk,
                    customGradleJvmArgs = prefs.customGradleJvmArgs,
                    customProguardRules = prefs.customProguardRules,
                )
            }
            _uiState.update {
                it.copy(
                    scannedProject = repaired,
                    config = it.config.copy(packageName = repaired.detectedPackageName),
                    userMessage = if (repaired.unresolvedErrors > 0) {
                        "Auto-Repair complete: ${repaired.resolvedCount} resolved, ${repaired.unresolvedErrors} error(s) need manual review."
                    } else {
                        "Auto-Repair complete: ${repaired.resolvedCount} issue(s) resolved, 0 unresolved errors."
                    },
                    isErrorBanner = repaired.unresolvedErrors > 0,
                )
            }
        }
    }

    fun openFileEditor(entry: ProjectFileEntry) {
        _uiState.update { it.copy(editingFile = entry) }
    }

    fun closeFileEditor() {
        _uiState.update { it.copy(editingFile = null) }
    }

    fun saveEditedFile(path: String, newContent: String) {
        val proj = _uiState.value.scannedProject ?: return
        val updatedFiles = proj.files.map { f ->
            if (f.path == path) {
                f.copy(
                    content = newContent.toByteArray(Charsets.UTF_8),
                    status = FileStatus.AUTO_FIXED,
                    note = "Edited in ApkForge Studio",
                )
            } else {
                f
            }
        }
        _uiState.update {
            it.copy(
                scannedProject = proj.copy(files = updatedFiles),
                editingFile = null,
                userMessage = "Saved changes to $path",
                isErrorBanner = false,
            )
        }
    }

    fun addProjectFile(rawPath: String, content: String) {
        val proj = _uiState.value.scannedProject ?: return
        val cleanPath = rawPath.trim().replace('\\', '/').trimStart('/')
        if (cleanPath.isBlank() || cleanPath.contains("..")) {
            showMessage("Enter a valid relative file path.", isError = true)
            return
        }
        val entry = ProjectFileEntry(
            path = cleanPath,
            content = content.toByteArray(Charsets.UTF_8),
            status = FileStatus.AUTO_CREATED,
            note = "Created manually in Studio",
        )
        val merged = (proj.files.filterNot { it.path == cleanPath } + entry).sortedBy { it.path }
        _uiState.update {
            it.copy(
                scannedProject = proj.copy(files = merged),
                userMessage = "Added '$cleanPath'",
                isErrorBanner = false,
            )
        }
    }

    fun deleteProjectFile(path: String) {
        val proj = _uiState.value.scannedProject ?: return
        _uiState.update {
            it.copy(
                scannedProject = proj.copy(files = proj.files.filterNot { f -> f.path == path }),
                editingFile = null,
                userMessage = "Removed '$path'",
                isErrorBanner = false,
            )
        }
    }

    /**
     * Real on-device APK Re-Signer & ZipAligner: strips previous signatures,
     * aligns stored entries (4B/4KB), and signs ANY .apk with the active keystore (v1 + v2).
     */
    fun resignExistingApk(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isResigning = true) }
            try {
                val allKeys = keystores.value
                val selectedEntity = allKeys.firstOrNull { it.id == _uiState.value.selectedKeystoreId }
                    ?: allKeys.firstOrNull { it.isDefault }
                    ?: repository.ensureDefaultKeystore()
                val creds = repository.unlockCredentials(selectedEntity)

                val (outFile, report) = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val name = (queryDisplayName(uri) ?: "app.apk").substringBeforeLast('.')
                    val entries = LinkedHashMap<String, ApkEntryInput>()
                    cr.openInputStream(uri)?.use { input ->
                        ZipInputStream(input).use { zis ->
                            while (true) {
                                val e = zis.nextEntry ?: break
                                if (!e.isDirectory) {
                                    val norm = e.name.replace('\\', '/').trimStart('/')
                                    if (norm.isNotBlank() && !norm.contains("..")) {
                                        val data = zis.readBytes()
                                        val ext = norm.substringAfterLast('.', "").lowercase()
                                        val mustStore = norm.equals("resources.arsc", ignoreCase = true) ||
                                            ext in setOf("png", "jpg", "jpeg", "webp", "so", "mp3", "mp4", "ogg", "wav")
                                        entries[norm] = ApkEntryInput(norm, data, stored = mustStore)
                                    }
                                }
                                zis.closeEntry()
                            }
                        }
                    } ?: throw IllegalStateException("Could not open APK file.")

                    val cleanName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val dest = File(ApkForgeBuilder.buildsDir(getApplication()), "${cleanName}_resigned_${UUID.randomUUID().toString().take(5)}.apk")
                    ApkSignerEngine.buildAndSignApk(entries.values.toList(), creds, dest)
                    val rep = ApkInspector.inspect(dest)
                    dest to rep
                }

                val cryptoOk = report.hasV2Signature && report.v2SignatureValid && report.hasManifest
                val scheme = buildString {
                    if (report.hasV1Signature) append("v1")
                    if (report.hasV1Signature && report.hasV2Signature) append(" + ")
                    if (report.hasV2Signature) append("v2")
                }.ifBlank { "Unsigned" }

                if (cryptoOk) {
                    repository.saveBuildRecord(
                        sourceZipName = "${outFile.name} (Re-Signed)",
                        result = ApkBuildResult(
                            success = true,
                            apkPath = outFile.absolutePath,
                            repairedZipPath = "",
                            appName = report.packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                            packageName = report.packageName,
                            versionName = report.versionName,
                            versionCode = report.versionCode,
                            apkSizeBytes = outFile.length(),
                            durationMs = 0L,
                            keystoreAlias = creds.alias,
                            certSha256 = creds.sha256Fingerprint,
                            issuesFound = report.warnings.size,
                            issuesFixed = 0,
                            filesAutoCreated = 0,
                            signatureScheme = scheme,
                            isZipAligned = report.isZipAligned,
                            logs = emptyList(),
                            buildModeLabel = "Re-Signed & 16KB Aligned",
                        ),
                    )
                }

                _uiState.update {
                    it.copy(
                        isResigning = false,
                        inspectedReport = report,
                        activeTab = StudioTab.TOOLS,
                        userMessage = if (cryptoOk) {
                            "Re-signed & crypto-verified '${outFile.name}' ($scheme)!"
                        } else {
                            "Re-sign warnings: ${report.warnings.joinToString()}"
                        },
                        isErrorBanner = !cryptoOk,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isResigning = false,
                        userMessage = e.message ?: "APK re-signing failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun setCustomIconFromUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Unable to read selected image.")
                }
                _uiState.update {
                    it.copy(
                        config = it.config.copy(customIconPngBytes = bytes),
                        userMessage = "Custom app icon loaded — will be embedded across all densities.",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Icon selection failed.", isError = true)
            }
        }
    }

    fun clearCustomIcon() {
        _uiState.update {
            it.copy(
                config = it.config.copy(customIconPngBytes = null),
                userMessage = "Reset to default ApkForge launcher icon.",
                isErrorBanner = false,
            )
        }
    }

    /**
     * One-Click Build Real Signed APK!
     */
    fun buildRealApk() {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Select a ZIP file or try a sample project first.", isError = true)
            return
        }
        if (_uiState.value.isBuilding) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    buildProgress = 0.05f,
                    buildStageLabel = "Preparing keystore...",
                    buildLogs = emptyList(),
                    lastBuildResult = null,
                )
            }

            try {
                val allKeys = keystores.value
                val selectedEntity = allKeys.firstOrNull { it.id == _uiState.value.selectedKeystoreId }
                    ?: allKeys.firstOrNull { it.isDefault }
                    ?: repository.ensureDefaultKeystore()

                val credentials = repository.unlockCredentials(selectedEntity)
                val prefs = _uiState.value.studioSettings
                val cfg = _uiState.value.config.copy(
                    appName = _uiState.value.config.appName.ifBlank { project.detectedAppName },
                    packageName = _uiState.value.config.packageName.ifBlank { project.detectedPackageName },
                )

                var stageStart = System.currentTimeMillis()
                var lastStage = "PREP"
                val metrics = mutableListOf<BuildProfileMetric>()

                val (repaired, result) = withContext(Dispatchers.Default) {
                    ApkForgeBuilder.buildApk(
                        context = getApplication(),
                        project = project,
                        options = cfg,
                        credentials = credentials,
                        customGradleJvmArgs = prefs.customGradleJvmArgs,
                        customProguardRules = prefs.customProguardRules,
                    ) { step, total, log ->
                        val now = System.currentTimeMillis()
                        if (log.stage != lastStage) {
                            val elapsed = (now - stageStart).coerceAtLeast(1L)
                            synchronized(metrics) { metrics += BuildProfileMetric(lastStage, elapsed) }
                            lastStage = log.stage
                            stageStart = now
                        }
                        _uiState.update { st ->
                            st.copy(
                                buildProgress = (step.toFloat() / total.toFloat()).coerceIn(0.05f, 1f),
                                buildStageLabel = log.stage,
                                buildLogs = st.buildLogs + log,
                            )
                        }
                    }
                }
                val finalElapsed = (System.currentTimeMillis() - stageStart).coerceAtLeast(1L)
                synchronized(metrics) { metrics += BuildProfileMetric(lastStage, finalElapsed) }

                if (result.success) {
                    repository.saveBuildRecord(project.sourceZipName, result)
                }

                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        buildProgress = if (result.success) 1f else 0f,
                        buildStageLabel = if (result.success) "COMPLETE" else "FAILED",
                        scannedProject = repaired,
                        lastBuildResult = result,
                        selectedKeystoreId = selectedEntity.id,
                        buildStageMetrics = metrics.toList(),
                        userMessage = if (result.success) {
                            "Real signed APK ready (${ApkForgeBuilder.formatBytes(result.apkSizeBytes)})!"
                        } else {
                            result.errorMessage ?: "Build failed."
                        },
                        isErrorBanner = !result.success,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        buildProgress = 0f,
                        buildStageLabel = "ERROR",
                        userMessage = e.message ?: "Build failed unexpectedly.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun createKeystore(request: CreateKeystoreRequest) {
        viewModelScope.launch {
            try {
                val created = repository.createKeystore(request)
                _uiState.update {
                    it.copy(
                        selectedKeystoreId = created.id,
                        userMessage = "Created real RSA-2048 keystore '${created.alias}'.",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Failed to create keystore.", isError = true)
            }
        }
    }

    fun importKeystoreFromUri(uri: Uri, password: String, label: String, alias: String?) {
        viewModelScope.launch {
            try {
                val (fileName, bytes) = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val name = queryDisplayName(uri) ?: "imported.p12"
                    val data = cr.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Unable to read keystore file.")
                    name to data
                }
                val imported = repository.importKeystore(fileName, bytes, password, label, alias)
                _uiState.update {
                    it.copy(
                        selectedKeystoreId = imported.id,
                        userMessage = "Imported keystore '${imported.alias}' (${imported.format}).",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Keystore import failed.", isError = true)
            }
        }
    }

    fun setDefaultKeystore(id: Long) {
        viewModelScope.launch {
            repository.setDefaultKeystore(id)
            _uiState.update {
                it.copy(
                    selectedKeystoreId = id,
                    userMessage = "Default signing keystore updated.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun deleteKeystore(entity: KeystoreEntity) {
        viewModelScope.launch {
            repository.deleteKeystore(entity)
            showMessage("Deleted keystore '${entity.label}'.")
        }
    }

    fun deleteBuild(record: BuildHistoryEntity) {
        viewModelScope.launch {
            repository.deleteBuildRecord(record)
            showMessage("Removed build record.")
        }
    }

    fun inspectApkFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(inspectingApk = true, inspectedReport = null) }
            try {
                val report = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    val name = queryDisplayName(uri) ?: "inspected.apk"
                    val temp = File(getApplication<Application>().cacheDir, "inspect_${System.currentTimeMillis()}.apk")
                    cr.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { out -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Unable to open APK file.")
                    val rep = ApkInspector.inspect(temp).copy(fileName = name)
                    temp.delete()
                    rep
                }
                _uiState.update {
                    it.copy(
                        inspectingApk = false,
                        inspectedReport = report,
                        activeTab = StudioTab.TOOLS,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        inspectingApk = false,
                        userMessage = e.message ?: "Failed to inspect APK.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun inspectApkFile(file: File) {
        viewModelScope.launch {
            _uiState.update { it.copy(inspectingApk = true, inspectedReport = null) }
            try {
                val report = withContext(Dispatchers.IO) { ApkInspector.inspect(file) }
                _uiState.update {
                    it.copy(
                        inspectingApk = false,
                        inspectedReport = report,
                        activeTab = StudioTab.TOOLS,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        inspectingApk = false,
                        userMessage = e.message ?: "APK inspection failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun clearInspectedReport() {
        _uiState.update { it.copy(inspectedReport = null) }
    }

    fun setCompareBaseFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isComparingApks = true) }
            try {
                val rep = inspectUriToTemp(uri)
                val target = _uiState.value.diffTargetReport
                val diff = if (target != null) ApkDiffAnalyzer.compare(rep, target) else null
                _uiState.update {
                    it.copy(
                        isComparingApks = false,
                        diffBaseReport = rep,
                        diffReport = diff,
                        userMessage = "Loaded base APK '${rep.fileName}' for comparison.",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isComparingApks = false,
                        userMessage = e.message ?: "Failed to read base APK.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun setCompareTargetFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isComparingApks = true) }
            try {
                val rep = inspectUriToTemp(uri)
                val base = _uiState.value.diffBaseReport
                val diff = if (base != null) ApkDiffAnalyzer.compare(base, rep) else null
                _uiState.update {
                    it.copy(
                        isComparingApks = false,
                        diffTargetReport = rep,
                        diffReport = diff,
                        userMessage = if (diff != null) {
                            if (diff.canUpdateInPlace) "Compare ready: In-place update compatible!"
                            else "Compare ready: Update compatibility warning!"
                        } else {
                            "Loaded target APK '${rep.fileName}'."
                        },
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isComparingApks = false,
                        userMessage = e.message ?: "Failed to read target APK.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun clearDiffReport() {
        _uiState.update {
            it.copy(diffBaseReport = null, diffTargetReport = null, diffReport = null)
        }
    }

    private suspend fun inspectUriToTemp(uri: Uri): ApkInspectionReport = withContext(Dispatchers.IO) {
        val cr = getApplication<Application>().contentResolver
        val name = queryDisplayName(uri) ?: "compare.apk"
        val temp = File(getApplication<Application>().cacheDir, "cmp_${UUID.randomUUID().toString().take(6)}.apk")
        try {
            cr.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Unable to open APK file.")
            ApkInspector.inspect(temp).copy(fileName = name)
        } finally {
            temp.delete()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            getApplication<Application>().contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    // --- ON-DEVICE PACKAGE RESOLVER & OFFLINE CACHE ---

    fun refreshPackageCache() {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) { PackageInstallerEngine.listCached(getApplication()) }
            val bytes = entries.sumOf { it.sizeBytes }
            _uiState.update { it.copy(packageCacheEntries = entries, packageCacheBytes = bytes) }
        }
    }

    fun resolveAndCacheProjectPackages() {
        val proj = _uiState.value.scannedProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isResolvingPackages = true, userMessage = "Resolving & caching dependencies from official registries…", isErrorBanner = false) }
            val results = withContext(Dispatchers.IO) {
                val manifests = DependencyEngine.detectAll(proj)
                val out = mutableListOf<ResolvedPackageInfo>()
                for (manifest in manifests) {
                    val eco = PackageInstallerEngine.ecosystemForManifest(manifest.path) ?: continue
                    for (pkg in manifest.packages.take(20)) {
                        val resolved = PackageInstallerEngine.resolvePackage(eco, pkg)
                        val cached = if (resolved.isResolved && resolved.downloadUrl.isNotBlank()) {
                            PackageInstallerEngine.downloadAndCache(getApplication(), resolved)
                        } else {
                            resolved
                        }
                        out.add(cached)
                    }
                }
                out
            }
            val entries = withContext(Dispatchers.IO) { PackageInstallerEngine.listCached(getApplication()) }
            val bytes = entries.sumOf { it.sizeBytes }
            val okCount = results.count { it.isResolved }
            val dlCount = results.count { it.isCached }
            _uiState.update {
                it.copy(
                    isResolvingPackages = false,
                    resolvedPackages = results,
                    packageCacheEntries = entries,
                    packageCacheBytes = bytes,
                    userMessage = if (results.isEmpty()) {
                        "No supported package manifests found in project."
                    } else {
                        "Resolved $okCount/${results.size} package(s), cached $dlCount archive(s) offline."
                    },
                    isErrorBanner = results.isNotEmpty() && okCount == 0,
                )
            }
        }
    }

    fun pinResolvedVersionsToProject() {
        val proj = _uiState.value.scannedProject ?: return
        val resolvedPy = _uiState.value.resolvedPackages
            .filter { it.ecosystem == PackageEcosystem.PYPI && it.isResolved }
            .associate { it.name to it.version }
        if (resolvedPy.isEmpty()) {
            _uiState.update { it.copy(userMessage = "Resolve Python packages first to pin requirements.txt versions.", isErrorBanner = true) }
            return
        }
        val updatedFiles = proj.files.map { f ->
            if (f.path.equals("requirements.txt", true) || f.path.endsWith("/requirements.txt", true)) {
                val pinned = PackageInstallerEngine.pinRequirementsTxt(f.textContent(), resolvedPy)
                f.copy(
                    content = pinned.toByteArray(Charsets.UTF_8),
                    status = FileStatus.AUTO_FIXED,
                    note = "Pinned ${resolvedPy.size} exact PyPI version(s)",
                )
            } else f
        }
        _uiState.update {
            it.copy(
                scannedProject = proj.copy(files = updatedFiles),
                userMessage = "Pinned ${resolvedPy.size} resolved PyPI version(s) into requirements.txt.",
                isErrorBanner = false,
            )
        }
    }

    fun bundleCachedPackagesIntoProject() {
        val proj = _uiState.value.scannedProject ?: return
        viewModelScope.launch {
            val (updated, added) = withContext(Dispatchers.IO) {
                PackageInstallerEngine.bundleCachedIntoProject(getApplication(), proj)
            }
            _uiState.update {
                it.copy(
                    scannedProject = updated,
                    userMessage = if (added > 0) "Bundled $added cached package archive(s) into vendor_offline/." else "No new cached archives to bundle.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun clearPackageCache() {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) { PackageInstallerEngine.clearCache(getApplication()) }
            _uiState.update {
                it.copy(
                    packageCacheEntries = emptyList(),
                    packageCacheBytes = 0L,
                    resolvedPackages = emptyList(),
                    userMessage = "Cleared $removed cached package archive(s).",
                    isErrorBanner = false,
                )
            }
        }
    }

    // --- LIVE APK SANDBOX SMOKE TESTER ---

    fun runSandboxTestOnLastBuild() {
        val path = _uiState.value.lastBuildResult?.apkPath ?: return
        val file = File(path)
        if (!file.exists()) {
            _uiState.update { it.copy(userMessage = "Last built APK file not found on disk.", isErrorBanner = true) }
            return
        }
        runSandboxForFile(file)
    }

    fun runSandboxTestFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningSandboxTest = true) }
            val temp = withContext(Dispatchers.IO) {
                val dest = File(getApplication<Application>().cacheDir, "sandbox_${UUID.randomUUID().toString().take(6)}.apk")
                val cr = getApplication<Application>().contentResolver
                val ok = cr.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                    true
                } ?: false
                if (ok) dest else null
            }
            if (temp == null) {
                _uiState.update { it.copy(isRunningSandboxTest = false, userMessage = "Unable to open APK file.", isErrorBanner = true) }
                return@launch
            }
            try {
                val report = ApkSandboxTester.runFullSmokeTest(getApplication(), temp)
                _uiState.update {
                    it.copy(
                        isRunningSandboxTest = false,
                        sandboxReport = report,
                        userMessage = if (report.overallPassed) "Sandbox smoke test PASSED!" else "Sandbox test found ${report.checks.count { !it.passed }} issue(s).",
                        isErrorBanner = !report.overallPassed,
                    )
                }
            } finally {
                temp.delete()
            }
        }
    }

    private fun runSandboxForFile(apkFile: File) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningSandboxTest = true) }
            val report = ApkSandboxTester.runFullSmokeTest(getApplication(), apkFile)
            _uiState.update {
                it.copy(
                    isRunningSandboxTest = false,
                    sandboxReport = report,
                    userMessage = if (report.overallPassed) {
                        if (report.webEntryTested) "Sandbox PASSED (${report.domNodeCount} DOM nodes, ${report.loadTimeMs} ms)." else "Static APK sandbox checks PASSED."
                    } else {
                        "Sandbox found ${report.runtimeErrors.size} runtime error(s) / failed check(s)."
                    },
                    isErrorBanner = !report.overallPassed,
                )
            }
        }
    }

    fun openSandboxPreview() {
        val preview = _uiState.value.sandboxReport?.previewHtmlPath ?: return
        _uiState.update { it.copy(sandboxPreviewPath = preview) }
    }

    fun closeSandboxPreview() {
        _uiState.update { it.copy(sandboxPreviewPath = null) }
    }

    // --- Advanced Cloud CI, Git Import, AI Auto-Fix, Linter, Manifest/.env, Profiles & Live Preview ---

    fun setExtendedCiFramework(framework: ExtendedCiFramework) {
        _uiState.update { it.copy(selectedCiFramework = framework) }
    }

    fun updateRunnerConfig(transform: (RunnerConfig) -> RunnerConfig) {
        _uiState.update { it.copy(runnerConfig = transform(it.runnerConfig)) }
    }

    fun resolveEffectiveWorkflowYaml(): String {
        val state = _uiState.value
        val project = state.scannedProject
        val projectType = project?.projectType ?: ProjectType.ANDROID_PROJECT
        val appName = state.config.appName.ifBlank { project?.detectedAppName ?: "ApkForgeApp" }
        val pkgName = state.config.packageName.ifBlank { project?.detectedPackageName ?: "com.apkforge.app" }
        val versionName = state.config.versionName.ifBlank { "1.0.0" }
        val versionCode = state.config.versionCode.coerceAtLeast(1)
        val safeArtifact = appName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "apkforge-app" }
        val base = if (state.selectedCiFramework != ExtendedCiFramework.AUTO) {
            ExtendedCloudWorkflows.generateWorkflow(
                framework = state.selectedCiFramework,
                appName = appName,
                packageName = pkgName,
                config = state.cloudBuildConfig,
                runner = state.runnerConfig,
            )
        } else {
            CloudWorkflowTemplates.generateWorkflowYaml(
                type = projectType,
                appName = appName,
                packageName = pkgName,
                versionName = versionName,
                versionCode = versionCode,
                config = state.cloudBuildConfig,
            )
        }
        return ExtendedCloudWorkflows.applyRunnerAndBundletool(
            yaml = base,
            safeArtifact = safeArtifact,
            runner = state.runnerConfig,
            isAab = state.cloudBuildConfig.isAab,
        )
    }

    fun importFromGitUrl(rawUrl: String, branchOverride: String = "") {
        val parsed = GitRepoImporter.parseRepoUrl(rawUrl)
        if (parsed == null) {
            showMessage("Enter a valid GitHub or GitLab repo URL (or owner/repo).", isError = true)
            return
        }
        if (!CloudBuildEngine.isOnline(getApplication())) {
            showMessage("Internet connection required to import a Git repository.", isError = true)
            return
        }
        if (_uiState.value.isImportingRepo) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingRepo = true, isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            try {
                val token = _uiState.value.cloudAuth.githubToken
                val (fileName, bytes) = withContext(Dispatchers.IO) {
                    GitRepoImporter.downloadRepoZip(parsed, branchOverride.ifBlank { null }, token)
                }
                processZipBytes(fileName, bytes)
                _uiState.update {
                    it.copy(
                        isImportingRepo = false,
                        activeTab = StudioTab.FORGE,
                        userMessage = "Imported ${parsed.host.label} repo ${parsed.displayName}!",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImportingRepo = false,
                        isScanning = false,
                        userMessage = e.message ?: "Git repository import failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun aiAutoFixCloudRun(runId: Long, autoRetryPush: Boolean = true) {
        val state = _uiState.value
        val project = state.scannedProject ?: run {
            showMessage("Load the project ZIP first so AI can patch its files.", isError = true)
            return
        }
        val auth = state.cloudAuth
        if (state.isAiAutoFixingRunId != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAiAutoFixingRunId = runId, aiFixExplanation = "") }
            try {
                var logText = state.runLogs[runId]
                if (logText.isNullOrBlank()) {
                    logText = withContext(Dispatchers.IO) {
                        CloudBuildEngine.fetchRunLogs(auth.githubToken, auth.selectedOwner, auth.selectedRepo, runId)
                    }
                    _uiState.update { it.copy(runLogs = it.runLogs + (runId to logText)) }
                }
                val fixResult = CloudAiAutoFixer.diagnoseAndPatchFromLog(
                    project = project,
                    buildLog = logText,
                    languageCode = state.studioSettings.appLanguage,
                )
                _uiState.update {
                    it.copy(
                        isAiAutoFixingRunId = null,
                        scannedProject = fixResult.patchedProject,
                        aiFixExplanation = "${fixResult.explanation} (${fixResult.patches.size} file(s) patched)",
                        userMessage = "AI patched ${fixResult.patches.size} file(s)! ${if (autoRetryPush) "Re-triggering Cloud CI..." else "Review in Files tab."}",
                        isErrorBanner = false,
                    )
                }
                if (autoRetryPush && auth.githubToken.isNotBlank() && auth.selectedRepo.isNotBlank()) {
                    pushAndBuildInCloud(resolveEffectiveWorkflowYaml())
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAiAutoFixingRunId = null,
                        userMessage = e.message ?: "AI auto-fix failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun aiGenerateProjectFromPrompt(description: String, targetLanguage: String) {
        if (description.isBlank()) {
            showMessage("Describe the app you want AI to generate.", isError = true)
            return
        }
        if (_uiState.value.isAiGeneratingProject) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAiGeneratingProject = true, isScanning = true) }
            try {
                val (fileName, zipBytes) = CloudAiAutoFixer.generateProjectFromPrompt(
                    description = description,
                    targetLanguage = targetLanguage,
                    packagePrefix = _uiState.value.studioSettings.defaultPackagePrefix.ifBlank { "com.apkforge" },
                )
                processZipBytes(fileName, zipBytes)
                _uiState.update {
                    it.copy(
                        isAiGeneratingProject = false,
                        activeTab = StudioTab.FORGE,
                        userMessage = "Generated multi-file $targetLanguage project '$fileName'!",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAiGeneratingProject = false,
                        isScanning = false,
                        userMessage = e.message ?: "AI project generation failed.",
                        isErrorBanner = true,
                    )
                }
            }
        }
    }

    fun runPreBuildLinter() {
        val state = _uiState.value
        val project = state.scannedProject ?: run {
            showMessage("Load a project ZIP first to run the pre-build linter.", isError = true)
            return
        }
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                PreBuildLinter.validate(project, state.config.targetSdk)
            }
            _uiState.update {
                it.copy(
                    lintReport = report,
                    userMessage = if (report.isReady) {
                        "Pre-build lint PASSED (${report.warnCount} warning(s))."
                    } else {
                        "Found ${report.errorCount} error(s) and ${report.warnCount} warning(s)!"
                    },
                    isErrorBanner = !report.isReady,
                )
            }
        }
    }

    fun updateEnvDraft(rawEnv: String) {
        _uiState.update { it.copy(envDraftText = rawEnv) }
    }

    fun applyManifestSnapshot(snapshot: ManifestConfigSnapshot) {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Load a project ZIP first to edit AndroidManifest.", isError = true)
            return
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.Default) {
                ManifestAndEnvEngine.applyManifestConfig(project, snapshot)
            }
            _uiState.update {
                it.copy(
                    scannedProject = updated,
                    userMessage = "Updated AndroidManifest (${snapshot.enabledPermissions.size} permissions)${if (snapshot.viewBindingEnabled) " + ViewBinding" else ""}.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun applyEnvDraftToProject(rawEnv: String = _uiState.value.envDraftText) {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Load a project ZIP first to inject .env secrets.", isError = true)
            return
        }
        val parsed = ManifestAndEnvEngine.parseEnv(rawEnv)
        if (parsed.isEmpty()) {
            showMessage("Add at least one KEY=VALUE line first.", isError = true)
            return
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.Default) {
                ManifestAndEnvEngine.injectEnvIntoProject(project, parsed)
            }
            _uiState.update {
                it.copy(
                    envDraftText = rawEnv,
                    scannedProject = updated,
                    userMessage = "Injected ${parsed.size} .env key(s) into assets/apkforge_env.json & BuildConfig!",
                    isErrorBanner = false,
                )
            }
        }
    }

    suspend fun exportFixedGradleProjectZip(): File? {
        val state = _uiState.value
        val project = state.scannedProject ?: return null
        val appName = state.config.appName.ifBlank { project.detectedAppName }
        val yaml = resolveEffectiveWorkflowYaml()
        return withContext(Dispatchers.IO) {
            runCatching {
                GradleProjectExporter.exportProjectZip(getApplication(), project, yaml, appName)
            }.getOrNull()
        }
    }

    fun saveCurrentBuildProfile(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) {
            showMessage("Enter a profile name first.", isError = true)
            return
        }
        val state = _uiState.value
        val profile = SavedBuildProfile(
            name = trimmed,
            languageHint = state.scannedProject?.primaryLanguage ?: state.selectedCiFramework.label,
            packagePrefix = state.config.packageName.substringBeforeLast('.', "com.apkforge"),
            buildMode = state.buildEngineMode.name,
            buildType = state.cloudBuildConfig.buildType,
            outputFormat = state.cloudBuildConfig.outputFormat,
            frameworkId = state.selectedCiFramework.id,
            useSelfHostedRunner = state.runnerConfig.useSelfHosted,
            runnerLabels = state.runnerConfig.runnerLabels,
            dockerImage = state.runnerConfig.dockerImage,
            enableProguard = state.cloudBuildConfig.enableProguard,
            align16Kb = true,
        )
        val updated = (listOf(profile) + state.savedProfiles).take(25)
        _uiState.update {
            it.copy(
                savedProfiles = updated,
                userMessage = "Saved build profile '$trimmed'.",
                isErrorBanner = false,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            BuildProfileStore.saveAll(getApplication(), updated)
        }
    }

    fun applyBuildProfile(profile: SavedBuildProfile) {
        val fw = ExtendedCiFramework.entries.firstOrNull { it.id == profile.frameworkId } ?: ExtendedCiFramework.AUTO
        val mode = if (profile.buildMode == "ONLINE") BuildEngineMode.ONLINE else BuildEngineMode.OFFLINE
        _uiState.update { st ->
            st.copy(
                buildEngineMode = mode,
                selectedCiFramework = fw,
                cloudBuildConfig = st.cloudBuildConfig.copy(
                    buildType = profile.buildType,
                    outputFormat = profile.outputFormat,
                    enableProguard = profile.enableProguard,
                ),
                runnerConfig = st.runnerConfig.copy(
                    useSelfHosted = profile.useSelfHostedRunner,
                    runnerLabels = profile.runnerLabels,
                    dockerImage = profile.dockerImage,
                ),
                userMessage = "Applied profile '${profile.name}' (${fw.label}).",
                isErrorBanner = false,
            )
        }
    }

    fun deleteBuildProfile(id: String) {
        val updated = _uiState.value.savedProfiles.filterNot { it.id == id }
        _uiState.update { it.copy(savedProfiles = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            BuildProfileStore.saveAll(getApplication(), updated)
        }
    }

    fun toggleBackgroundCloudWatcher(enabled: Boolean) {
        val ctx = getApplication<Application>()
        if (enabled) {
            val ok = CloudBuildWatchService.schedule(ctx)
            setNotifyCloudBuildDone(true)
            _uiState.update {
                it.copy(
                    backgroundWatchEnabled = ok,
                    userMessage = if (ok) "Background Cloud CI watcher scheduled (every 15 min)." else "Could not schedule JobScheduler watcher.",
                    isErrorBanner = !ok,
                )
            }
        } else {
            CloudBuildWatchService.cancel(ctx)
            _uiState.update {
                it.copy(
                    backgroundWatchEnabled = false,
                    userMessage = "Background Cloud CI watcher paused.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun openLiveWebPreview() {
        _uiState.update { it.copy(showLiveWebPreview = true) }
    }

    fun closeLiveWebPreview() {
        _uiState.update { it.copy(showLiveWebPreview = false) }
    }

    // --- Offline Pro Suite: Minifier, Visual Builder, Crash Checker, Shrinker, Snapshots, Backup, Device Check, Batch Queue & REPL ---

    fun setAutoFallbackOffline(enabled: Boolean) {
        _uiState.update { it.copy(autoFallbackOffline = enabled) }
    }

    fun optimizeWebAssetsOffline(obfuscateJs: Boolean) {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Load a project ZIP first to minify web assets.", isError = true)
            return
        }
        viewModelScope.launch {
            val (updated, report) = withContext(Dispatchers.Default) {
                WebAssetOptimizer.optimizeProject(project, obfuscateJsLocals = obfuscateJs)
            }
            _uiState.update {
                it.copy(
                    scannedProject = updated,
                    webMinifyReport = report,
                    userMessage = "Optimized ${report.filesProcessed} web file(s) (-${ApkForgeBuilder.formatBytes(report.bytesSaved)}).",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun runCrashFreeCheck() {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Load a project ZIP first.", isError = true)
            return
        }
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                OfflineCrashRuleEngine.analyze(project, _uiState.value.config.targetSdk)
            }
            _uiState.update {
                it.copy(
                    crashCheckReport = report,
                    userMessage = "Crash-free score: ${report.score}/100 (${report.risks.size} risk(s)).",
                    isErrorBanner = report.risks.any { r -> r.severity == "HIGH" },
                )
            }
        }
    }

    fun autoFixCrashRisks() {
        val project = _uiState.value.scannedProject ?: return
        viewModelScope.launch {
            val (updated, count) = withContext(Dispatchers.Default) {
                OfflineCrashRuleEngine.applyAutoFixes(project)
            }
            val recheck = withContext(Dispatchers.Default) {
                OfflineCrashRuleEngine.analyze(updated, _uiState.value.config.targetSdk)
            }
            _uiState.update {
                it.copy(
                    scannedProject = updated,
                    crashCheckReport = recheck,
                    userMessage = "Auto-fixed $count crash risk(s)! New score: ${recheck.score}/100.",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun scanUnusedResources() {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Load a project ZIP first.", isError = true)
            return
        }
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) { OfflineResourceShrinker.scanUnused(project) }
            _uiState.update {
                it.copy(
                    unusedResReport = report,
                    userMessage = "Found ${report.unusedPaths.size} unused resource(s) (${ApkForgeBuilder.formatBytes(report.reclaimableBytes)}).",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun shrinkUnusedResources() {
        val state = _uiState.value
        val project = state.scannedProject ?: return
        val paths = state.unusedResReport?.unusedPaths?.toSet().orEmpty()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val (updated, saved) = withContext(Dispatchers.Default) {
                OfflineResourceShrinker.removeUnused(project, paths)
            }
            _uiState.update {
                it.copy(
                    scannedProject = updated,
                    unusedResReport = null,
                    userMessage = "Shrunk ${paths.size} unused resource(s), saved ${ApkForgeBuilder.formatBytes(saved)}!",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun applyVisualLayoutToProject(nodes: List<VisualLayoutNode>, bgHex: String, accentHex: String) {
        val state = _uiState.value
        val pkg = state.config.packageName.ifBlank { "com.apkforge.visual" }
        val base = state.scannedProject ?: ProjectAnalyzer.analyzeZipBytes(
            "VisualApp.zip",
            OfflineSnippetLibrary.createSqlitePrefsTemplateZip().second,
        ).copy(sourceZipName = "VisualApp.zip")
        viewModelScope.launch {
            val updated = withContext(Dispatchers.Default) {
                OfflineVisualLayoutEngine.applyToProject(base, pkg, nodes, bgHex, accentHex)
            }
            _uiState.update {
                it.copy(
                    scannedProject = updated,
                    userMessage = "Generated XML + MainActivity.java (${nodes.size} widgets)!",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun saveProjectSnapshot(label: String) {
        val project = _uiState.value.scannedProject ?: run {
            showMessage("Load a project ZIP first to save a checkpoint.", isError = true)
            return
        }
        viewModelScope.launch {
            val snap = withContext(Dispatchers.IO) {
                ProjectSnapshotStore.saveSnapshot(getApplication(), project, label)
            }
            val list = withContext(Dispatchers.IO) { ProjectSnapshotStore.listSnapshots(getApplication()) }
            _uiState.update {
                it.copy(
                    snapshots = list,
                    userMessage = "Saved offline snapshot '${snap.label}' (${snap.fileCount} files).",
                    isErrorBanner = false,
                )
            }
        }
    }

    fun restoreProjectSnapshot(snap: ProjectSnapshot) {
        viewModelScope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    ProjectSnapshotStore.restoreSnapshot(getApplication(), snap, _uiState.value.scannedProject)
                }
                _uiState.update {
                    it.copy(
                        scannedProject = restored,
                        userMessage = "Rolled back to snapshot '${snap.label}'!",
                        isErrorBanner = false,
                    )
                }
            } catch (e: Exception) {
                showMessage(e.message ?: "Restore failed.", isError = true)
            }
        }
    }

    fun deleteProjectSnapshot(snapId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ProjectSnapshotStore.deleteSnapshot(getApplication(), snapId) }
            val list = withContext(Dispatchers.IO) { ProjectSnapshotStore.listSnapshots(getApplication()) }
            _uiState.update { it.copy(snapshots = list) }
        }
    }

    suspend fun exportEncryptedKeystoreBackup(password: String): File? {
        return withContext(Dispatchers.IO) {
            runCatching { KeystoreBackupEngine.createEncryptedBackupFile(getApplication(), password) }
                .onFailure { showMessage(it.message ?: "Encrypted backup failed.", isError = true) }
                .getOrNull()
        }
    }

    fun restoreEncryptedKeystoreBackup(uri: Uri, password: String) {
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Could not read backup file.")
                    KeystoreBackupEngine.restoreEncryptedBackup(getApplication(), bytes, password)
                }
                showMessage("Restored $count keystore file(s) from AES-256 backup!", isError = false)
            } catch (e: Exception) {
                showMessage(e.message ?: "Backup restore failed.", isError = true)
            }
        }
    }

    fun insertSnippetIntoProject(snippet: OfflineSnippet) {
        val state = _uiState.value
        val base = state.scannedProject ?: run {
            showMessage("Load a project ZIP first (or load SQLite template below).", isError = true)
            return
        }
        val entry = ProjectFileEntry(
            path = snippet.targetPath,
            content = snippet.code.toByteArray(Charsets.UTF_8),
            status = FileStatus.AUTO_CREATED,
            note = "Inserted snippet: ${snippet.title}",
        )
        val files = base.files.filterNot { it.path == snippet.targetPath } + entry
        _uiState.update {
            it.copy(
                scannedProject = base.copy(files = files.sortedBy { f -> f.path }),
                userMessage = "Added '${snippet.title}' at ${snippet.targetPath}!",
                isErrorBanner = false,
            )
        }
    }

    fun loadSampleSqlitePrefsApp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, lastBuildResult = null, buildLogs = emptyList()) }
            val (name, bytes) = withContext(Dispatchers.Default) {
                OfflineSnippetLibrary.createSqlitePrefsTemplateZip()
            }
            processZipBytes(name, bytes)
        }
    }

    fun runDeviceCompatCheck() {
        val report = _uiState.value.inspectedReport ?: run {
            showMessage("Inspect an APK first in APK Inspector above.", isError = true)
            return
        }
        val res = DeviceInstallChecker.check(getApplication(), report)
        _uiState.update {
            it.copy(
                deviceCompatResult = res,
                userMessage = if (res.compatible) "Device check PASSED (ready to install)!" else "Found compatibility/signature conflict!",
                isErrorBanner = !res.compatible,
            )
        }
    }

    fun enqueueBatchZipBuilds(uris: List<Uri>) {
        if (uris.isEmpty() || _uiState.value.isBatchBuilding) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBatchBuilding = true,
                    batchQueueTotal = uris.size,
                    batchQueueDone = 0,
                    batchQueueStatus = "Starting batch build for ${uris.size} ZIP(s)...",
                )
            }
            var okCount = 0
            val defaultKs = keystores.value.firstOrNull { it.id == _uiState.value.selectedKeystoreId }
                ?: keystores.value.firstOrNull { it.isDefault }
                ?: repository.ensureDefaultKeystore()
            val creds = repository.unlockCredentials(defaultKs)
            val prefs = _uiState.value.studioSettings
            uris.forEachIndexed { idx, uri ->
                _uiState.update {
                    it.copy(batchQueueStatus = "Building ${idx + 1}/${uris.size}...")
                }
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val cr = getApplication<Application>().contentResolver
                        val name = queryDisplayName(uri) ?: "batch_${idx + 1}.zip"
                        val data = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching false
                        val analyzed = ProjectAnalyzer.analyzeZipBytes(name, data)
                        val cfg = prefs.toBuildConfigDefaults(analyzed.detectedAppName, analyzed.detectedPackageName)
                        val (_, res) = ApkForgeBuilder.buildApk(
                            context = getApplication(),
                            project = analyzed,
                            options = cfg,
                            credentials = creds,
                            customGradleJvmArgs = prefs.customGradleJvmArgs,
                            customProguardRules = prefs.customProguardRules,
                        )
                        if (res.success) {
                            repository.saveBuildRecord(name, res)
                        }
                        res.success
                    }.getOrDefault(false)
                }
                if (ok) okCount++
                _uiState.update { it.copy(batchQueueDone = idx + 1) }
            }
            _uiState.update {
                it.copy(
                    isBatchBuilding = false,
                    batchQueueStatus = "Batch complete: $okCount/${uris.size} APK(s) signed!",
                    userMessage = "Batch queue finished: $okCount/${uris.size} APK(s) built!",
                    isErrorBanner = okCount == 0,
                )
            }
        }
    }

    fun runOfflineScriptRepl(language: String, code: String) {
        viewModelScope.launch {
            val out = withContext(Dispatchers.Default) {
                runCatching {
                    val tempZip = java.io.ByteArrayOutputStream().also { baos ->
                        java.util.zip.ZipOutputStream(baos).use { zos ->
                            val ext = when (language.lowercase()) {
                                "python" -> "py"
                                "rust" -> "rs"
                                "go" -> "go"
                                "c++" -> "cpp"
                                else -> "js"
                            }
                            zos.putNextEntry(java.util.zip.ZipEntry("script.$ext"))
                            zos.write(code.toByteArray(Charsets.UTF_8))
                            zos.closeEntry()
                        }
                    }.toByteArray()
                    val proj = ProjectAnalyzer.analyzeZipBytes("repl.zip", tempZip)
                    val gen = com.example.engine.MultiLangNativeCompiler.generateNativeJavaForProject(
                        proj, "REPL", "com.apkforge.repl", "1.0.0",
                    )
                    if (gen != null) {
                        val lines = Regex(""""([^"]*)\""|sb\.append\("([^"]*)"\)""")
                            .findAll(gen.second)
                            .map { (it.groupValues[1].ifBlank { it.groupValues[2] }) }
                            .filter { it.length in 2..120 && !it.startsWith("com.") }
                            .take(6)
                            .distinct()
                            .toList()
                        "Offline $language check OK (${gen.first} generated).\nExtracted output hints:\n" +
                            lines.joinToString("\n") { "• $it" }
                    } else {
                        "Transpiled $language offline syntax preview:\n" +
                            com.example.engine.UniversalTranspiler.transpilePythonToJs(code).take(500)
                    }
                }.getOrElse { "REPL error: ${it.message}" }
            }
            _uiState.update { it.copy(replOutput = out) }
        }
    }
}
