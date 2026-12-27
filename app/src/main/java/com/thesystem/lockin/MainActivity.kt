package com.thesystem.lockin

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin

// ============================================================================
// 1. MINIMALIST DESIGN SYSTEM (PURE BLACK & WHITE + FUNCTIONAL ACCENTS)
// ============================================================================
val PureBlack = Color(0xFF000000)
val SurfaceMatte = Color(0xFF0A0A0A)
val HairlineBorder = Color(0xFF1F1F1F)
val HairlineLight = Color(0xFF2E2E2E)
val SysBlue = Color(0xFF3B82F6)   // INT & Focus Gates
val SysGreen = Color(0xFF22C55E)  // STR, Verified Proofs & Recovery
val SysRed = Color(0xFFEF4444)    // Blocked Apps & Penalties

val SystemFontFamily = FontFamily.SansSerif

val SystemTypography = Typography(
    headlineLarge = TextStyle(fontFamily = SystemFontFamily, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.5).sp),
    titleMedium = TextStyle(fontFamily = SystemFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = SystemFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp),
    bodySmall = TextStyle(fontFamily = SystemFontFamily, fontWeight = FontWeight.Light, fontSize = 11.sp),
    labelSmall = TextStyle(fontFamily = SystemFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 1.6.sp)
)

// ============================================================================
// 2. ROOM SQLITE DATABASE (HUNTER PROFILE, PROOFS, MOOD & CHAT)
// ============================================================================
@Entity(tableName = "hunter_profile")
data class HunterProfile(
    @PrimaryKey val id: Int = 1,
    val name: String = "Hunter",
    val level: Int = 1,
    val xp: Int = 0,
    val hp: Int = 100,
    val maxHp: Int = 100,
    val intStat: Int = 10, // College Studies
    val strStat: Int = 10, // Physique & Workouts
    val chaStat: Int = 10, // Communication & Time Presence
    val streakDays: Int = 1,
    val penaltyZone: Boolean = false
) {
    fun getRank(): String = when {
        level >= 50 -> "NATIONAL LEVEL"
        level >= 35 -> "S-RANK"
        level >= 20 -> "A-RANK"
        level >= 12 -> "B-RANK"
        level >= 7  -> "C-RANK"
        level >= 3  -> "D-RANK"
        else        -> "E-RANK"
    }
    fun xpForNextLevel(): Int = level * 150
}

@Entity(tableName = "proof_entries")
data class ProofEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val dateLabel: String,
    val category: String, // "INT", "STR", "CHA"
    val title: String,
    val note: String,
    val photoPath: String,
    val photoHash: String,
    val xpAwarded: Int,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "mood_logs")
data class MoodLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val dateStr: String,
    val moodScore: Int,
    val recoveryMode: Boolean
)

@Entity(tableName = "chat_messages")
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val sender: String, // "USER" or "UNIT01"
    val text: String,
    val isCrisisAlert: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface SystemDao {
    @Query("SELECT * FROM hunter_profile WHERE id = 1")
    fun observeProfile(): Flow<HunterProfile?>

    @Query("SELECT * FROM hunter_profile WHERE id = 1")
    suspend fun getProfile(): HunterProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: HunterProfile)

    @Query("SELECT * FROM proof_entries ORDER BY timestamp DESC")
    fun observeProofs(): Flow<List<ProofEntry>>

    @Query("SELECT EXISTS(SELECT 1 FROM proof_entries WHERE photoHash = :hash)")
    suspend fun isDuplicateHash(hash: String): Boolean

    @Insert
    suspend fun insertProof(entry: ProofEntry)

    @Query("SELECT * FROM mood_logs ORDER BY id DESC LIMIT 7")
    suspend fun getRecentMoods(): List<MoodLog>

    @Insert
    suspend fun insertMood(mood: MoodLog)

    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC")
    fun observeChat(): Flow<List<ChatMessage>>

    @Insert
    suspend fun insertChat(msg: ChatMessage)
}

@Database(
    entities = [HunterProfile::class, ProofEntry::class, MoodLog::class, ChatMessage::class],
    version = 1,
    exportSchema = false
)
abstract class SystemDatabase : RoomDatabase() {
    abstract fun dao(): SystemDao

    companion object {
        @Volatile private var INSTANCE: SystemDatabase? = null
        fun get(context: Context): SystemDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SystemDatabase::class.java,
                    "the_system.db"
                ).build().also { INSTANCE = it }
            }
    }
}

// ============================================================================
// 3. SHARED PREFERENCES & MIUI-HARDENED ACCESSIBILITY BLOCKER
// ============================================================================
class SystemPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("the_system_prefs", Context.MODE_PRIVATE)

    var isRaidActive: Boolean
        get() = prefs.getBoolean("is_raid_active", false)
        set(v) = prefs.edit().putBoolean("is_raid_active", v).apply()

    var activeRaidEndMillis: Long
        get() = prefs.getLong("active_raid_end", 0L)
        set(v) = prefs.edit().putLong("active_raid_end", v).apply()

    var blockedPackages: Set<String>
        get() = prefs.getStringSet("blocked_packages", setOf(
            "com.instagram.android",
            "com.google.android.youtube"
        )) ?: emptySet()
        set(v) = prefs.edit().putStringSet("blocked_packages", v).apply()

    var geminiApiKey: String
        get() = prefs.getString("gemini_api_key", "") ?: ""
        set(v) = prefs.edit().putString("gemini_api_key", v).apply()

    var backendApiUrl: String
        get() = prefs.getString("backend_api_url", "") ?: ""
        set(v) = prefs.edit().putString("backend_api_url", v).apply()
}

data class InstalledAppItem(val name: String, val pkg: String, val blocked: Boolean)

fun queryInstalledUserApps(context: Context, blockedSet: Set<String>): List<InstalledAppItem> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
    return pm.queryIntentActivities(intent, 0)
        .mapNotNull { info ->
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName) return@mapNotNull null
            InstalledAppItem(info.loadLabel(pm).toString(), pkg, blockedSet.contains(pkg))
        }
        .distinctBy { it.pkg }
        .sortedBy { it.name.lowercase() }
}

class SystemBlockerService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return

        val prefs = SystemPrefs(this)
        if (!prefs.isRaidActive) return
        if (System.currentTimeMillis() > prefs.activeRaidEndMillis) {
            prefs.isRaidActive = false
            return
        }

        // Block selected distraction apps AND Android Settings (prevents force-stopping mid-raid)
        if (prefs.blockedPackages.contains(pkg) || pkg == "com.android.settings") {
            performGlobalAction(GLOBAL_ACTION_HOME)
            Toast.makeText(
                this,
                "[THE SYSTEM] Access Denied. Focus Gate is active.",
                Toast.LENGTH_SHORT
            ).show()
            val returnIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(returnIntent)
        }
    }
    override fun onInterrupt() {}
}

// ============================================================================
// 4. UNIT-01 ROBOT COMPANION REPOSITORY (GEMINI API + TELE MANAS SAFETY)
// ============================================================================
class CompanionRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun isCrisisText(text: String): Boolean {
        val lower = text.lowercase()
        val flags = listOf("kill myself", "suicide", "end my life", "want to die", "self harm", "hurt myself")
        return flags.any { lower.contains(it) }
    }

    suspend fun askUnit01(
        apiKey: String,
        userText: String,
        profile: HunterProfile,
        recentMoods: List<MoodLog>,
        recoveryMode: Boolean
    ): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        if (isCrisisText(userText)) {
            return@withContext Pair(
                "Stepping out of System mode: you don't have to carry this alone. Please reach out to someone you trust or call Tele MANAS (India's free, 24/7 confidential mental health helpline) at 14416 or 1-800-891-4416.",
                true
            )
        }

        if (apiKey.isBlank()) {
            val fallback = if (recoveryMode) {
                "Take a slow breath. A heavy day doesn't erase your progress. Pick one tiny 2-minute step—drink water or step outside—and reset without guilt."
            } else {
                "Telemetry active: Level ${profile.level} (${profile.getRank()}), HP ${profile.hp}/${profile.maxHp}. Add your free Google AI Studio key in Archive to activate full neural dialogue."
            }
            return@withContext Pair(fallback, false)
        }

        try {
            val sysPrompt = """
                You are UNIT-01, a minimalist sentient robot companion inside "The System".
                HUNTER DATA:
                - Rank: ${profile.getRank()} (Level ${profile.level}, HP: ${profile.hp}/${profile.maxHp}, Streak: ${profile.streakDays}d)
                - Stats: INT (College)=${profile.intStat}, STR (Physique)=${profile.strStat}, CHA (Communication & Presence)=${profile.chaStat}
                - Recent Moods: ${recentMoods.joinToString { "${it.dateStr}:${it.moodScore}/5" }.ifEmpty { "None" }}
                - Active Mode: ${if (recoveryMode) "RECOVERY_MODE (User feels low/overwhelmed)" else "STANDARD_MODE"}
                - Personal Focus: College study consistency, workouts without skipping, and intentional communication & time presence after a past breakup.

                RULES:
                1. In RECOVERY_MODE: Be calm, warm, and non-judgmental. Validate their feeling first, then suggest ONE tiny 2-minute action (water, sunlight, 5-min walk, or texting a friend).
                2. Keep replies concise (2-3 sentences max), grounded, and direct. Never use generic corporate filler.
            """.trimIndent()

            val payload = JSONObject().apply {
                put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysPrompt))))
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userText)))
                }))
                put("generationConfig", JSONObject().put("temperature", 0.7).put("maxOutputTokens", 220))
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3-flash-preview:generateContent?key=${apiKey.trim()}"
            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                val json = JSONObject(body)
                val reply = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                Pair(reply ?: "Signal steady. Stay locked in on today's remaining objective.", false)
            }
        } catch (e: Exception) {
            Pair("Neural link interrupted (${e.localizedMessage ?: "offline"}). Stay focused on your next verified step.", false)
        }
    }
}

// ============================================================================
// 5. MAIN ACTIVITY & JETPACK COMPOSE UI
// ============================================================================
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = SystemDatabase.get(this)
        val prefs = SystemPrefs(this)
        val companionRepo = CompanionRepository()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = PureBlack,
                    surface = SurfaceMatte,
                    primary = Color.White,
                    onPrimary = PureBlack,
                    onBackground = Color.White,
                    onSurface = Color.White
                ),
                typography = SystemTypography
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = PureBlack) {
                    TheSystemRootScreen(db = db, prefs = prefs, companionRepo = companionRepo)
                }
            }
        }
    }
}

@Composable
fun TheSystemRootScreen(
    db: SystemDatabase,
    prefs: SystemPrefs,
    companionRepo: CompanionRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { db.dao() }

    val profileState by dao.observeProfile().collectAsState(initial = null)
    val proofs by dao.observeProofs().collectAsState(initial = emptyList())
    val chatMessages by dao.observeChat().collectAsState(initial = emptyList())

    // Seed initial profile & greeting once
    LaunchedEffect(Unit) {
        if (dao.getProfile() == null) {
            dao.saveProfile(HunterProfile())
            dao.insertChat(
                ChatMessage(
                    sender = "UNIT01",
                    text = "System initialized. Track your college study gates (INT), workouts (STR), and communication discipline (CHA). Tap the floating ring below to navigate."
                )
            )
        }
    }

    val profile = profileState ?: HunterProfile()
    var activeTab by remember { mutableStateOf("STATUS") }
    var menuOpen by remember { mutableStateOf(false) }

    // Active Dungeon Raid state
    var raidTitle by remember { mutableStateOf("50m Deep Study Gate") }
    var raidCategory by remember { mutableStateOf("INT") }
    var raidDurationMins by remember { mutableIntStateOf(50) }
    var raidRemainingSec by remember { mutableIntStateOf(50 * 60) }
    var raidActive by remember { mutableStateOf(prefs.isRaidActive) }

    // Proof Camera Modal state
    var showProofCamera by remember { mutableStateOf(false) }
    var pendingTitle by remember { mutableStateOf("") }
    var pendingCategory by remember { mutableStateOf("INT") }
    var pendingXp by remember { mutableIntStateOf(60) }

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        if (granted) showProofCamera = true
    }

    // Countdown tick for active raid
    LaunchedEffect(raidActive) {
        while (raidActive && raidRemainingSec > 0) {
            delay(1000L)
            raidRemainingSec -= 1
            if (raidRemainingSec <= 0) {
                raidActive = false
                prefs.isRaidActive = false
                pendingTitle = raidTitle
                pendingCategory = raidCategory
                pendingXp = raidDurationMins + 25
                showProofCamera = true
            }
        }
    }

    fun launchProofCapture(title: String, category: String, xp: Int) {
        pendingTitle = title
        pendingCategory = category
        pendingXp = xp
        if (cameraGranted) {
            showProofCamera = true
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(PureBlack)) {
        // Main Viewport
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            when (activeTab) {
                "STATUS" -> StatusTab(
                    profile = profile,
                    onVerifyQuest = { title, cat, xp -> launchProofCapture(title, cat, xp) }
                )
                "DUNGEONS" -> DungeonsTab(
                    raidTitle = raidTitle,
                    raidCategory = raidCategory,
                    raidDurationMins = raidDurationMins,
                    raidRemainingSec = raidRemainingSec,
                    raidActive = raidActive,
                    onSelectPreset = { t, c, mins ->
                        if (!raidActive) {
                            raidTitle = t
                            raidCategory = c
                            raidDurationMins = mins
                            raidRemainingSec = mins * 60
                        }
                    },
                    onStartRaid = {
                        raidActive = true
                        prefs.isRaidActive = true
                        prefs.activeRaidEndMillis = System.currentTimeMillis() + (raidRemainingSec * 1000L)
                    },
                    onCompleteNow = {
                        raidActive = false
                        prefs.isRaidActive = false
                        raidRemainingSec = raidDurationMins * 60
                        launchProofCapture(raidTitle, raidCategory, raidDurationMins + 25)
                    },
                    onAbandonRaid = {
                        raidActive = false
                        prefs.isRaidActive = false
                        raidRemainingSec = raidDurationMins * 60
                        scope.launch {
                            dao.saveProfile(
                                profile.copy(
                                    hp = (profile.hp - 25).coerceAtLeast(0),
                                    penaltyZone = true
                                )
                            )
                        }
                    }
                )
                "COMPANION" -> CompanionTab(
                    messages = chatMessages,
                    onLogMood = { score ->
                        scope.launch {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            dao.insertMood(MoodLog(dateStr = today, moodScore = score, recoveryMode = score <= 2))
                        }
                    },
                    onSendMessage = { text, recovery ->
                        scope.launch {
                            dao.insertChat(ChatMessage(sender = "USER", text = text))
                            val moods = dao.getRecentMoods()
                            val (reply, isCrisis) = companionRepo.askUnit01(
                                apiKey = prefs.geminiApiKey,
                                userText = text,
                                profile = profile,
                                recentMoods = moods,
                                recoveryMode = recovery
                            )
                            dao.insertChat(ChatMessage(sender = "UNIT01", text = reply, isCrisisAlert = isCrisis))
                        }
                    }
                )
                "ARCHIVE" -> ArchiveTab(
                    context = context,
                    prefs = prefs,
                    proofs = proofs,
                    raidActive = raidActive
                )
            }
        }

        // Bottom Gradient + Floating Monochrome NCS Particle Soundwave Trigger
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(120.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, PureBlack.copy(alpha = 0.94f), PureBlack)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            NcsParticleOrbButton(onClick = { menuOpen = !menuOpen })
        }

        // Sleek Typographic Command Menu Overlay
        AnimatedVisibility(
            visible = menuOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180))
        ) {
            TypographicMenuOverlay(
                activeTab = activeTab,
                rank = profile.getRank(),
                onSelect = { tab ->
                    activeTab = tab
                    menuOpen = false
                },
                onClose = { menuOpen = false }
            )
        }

        // Live Zero-CV Camera Proof Modal
        if (showProofCamera) {
            ProofCameraOverlay(
                title = pendingTitle,
                category = pendingCategory,
                onVerified = { path, sha256, note ->
                    scope.launch {
                        if (dao.isDuplicateHash(sha256)) {
                            Toast.makeText(context, "Anti-Cheat: Duplicate capture rejected.", Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        val stamp = SimpleDateFormat("dd MMM, HH:mm", Locale.US).format(Date())
                        dao.insertProof(
                            ProofEntry(
                                dateLabel = stamp,
                                category = pendingCategory,
                                title = pendingTitle,
                                note = note,
                                photoPath = path,
                                photoHash = sha256,
                                xpAwarded = pendingXp
                            )
                        )
                        var newXp = profile.xp + pendingXp
                        var newLvl = profile.level
                        var newHp = profile.hp
                        while (newXp >= newLvl * 150) {
                            newXp -= newLvl * 150
                            newLvl += 1
                            newHp = profile.maxHp
                        }
                        dao.saveProfile(
                            profile.copy(
                                level = newLvl,
                                xp = newXp,
                                hp = newHp,
                                intStat = profile.intStat + if (pendingCategory == "INT") 1 else 0,
                                strStat = profile.strStat + if (pendingCategory == "STR") 1 else 0,
                                chaStat = profile.chaStat + if (pendingCategory == "CHA") 1 else 0,
                                penaltyZone = false
                            )
                        )
                        showProofCamera = false
                    }
                },
                onCancel = { showProofCamera = false }
            )
        }
    }
}

// ============================================================================
// 6. FLOATING MONOCHROME NCS PARTICLE VISUALIZER RING
// ============================================================================
@Composable
fun NcsParticleOrbButton(onClick: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "ncs_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Box(
        modifier = Modifier
            .size(80.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val baseRadius = size.minDimension * 0.29f
            val count = 96

            // Subtle ambient white radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = baseRadius * 1.45f
                ),
                radius = baseRadius * 1.45f,
                center = Offset(cx, cy)
            )

            // Warbling circular particle ring
            for (i in 0 until count) {
                val theta = (i.toFloat() / count) * (Math.PI * 2).toFloat()
                val w1 = sin(theta * 5f + phase * 2f) * 5.2f
                val w2 = cos(theta * 9f - phase * 3f) * 3.1f
                val w3 = sin(theta * 3f + phase) * 2.5f
                val r = baseRadius + w1 + w2 + w3

                val x = cx + cos(theta) * r
                val y = cy + sin(theta) * r
                val alpha = 0.45f + 0.55f * ((sin(theta * 4f + phase * 2f) + 1f) / 2f)

                drawCircle(
                    color = Color.White.copy(alpha = alpha),
                    radius = 2.1f + alpha * 1.4f,
                    center = Offset(x, y)
                )
            }
        }
    }
}

// ============================================================================
// 7. TYPOGRAPHIC MENU OVERLAY
// ============================================================================
@Composable
fun TypographicMenuOverlay(
    activeTab: String,
    rank: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit
) {
    val items = listOf(
        Triple("01", "Status", "STATUS" to "Hunter HUD, Attributes & Quests"),
        Triple("02", "Dungeons", "DUNGEONS" to "Focus Gates & Distraction Shield"),
        Triple("03", "UNIT-01", "COMPANION" to "Companion Chat, Mood & Recovery"),
        Triple("04", "Archive", "ARCHIVE" to "Progress Log, API Key & App Blacklist")
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack.copy(alpha = 0.96f))
            .statusBarsPadding()
            .padding(28.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("NAVIGATION", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                Text("THE SYSTEM", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Text(
                text = rank,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .border(1.dp, HairlineLight, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEach { (num, title, pair) ->
                val (key, subtitle) = pair
                val selected = activeTab == key
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) SurfaceMatte else Color.Transparent)
                        .clickable { onSelect(key) }
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(num, style = MaterialTheme.typography.labelSmall, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
                        Column {
                            Text(title, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 22.sp), color = Color.White)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                    if (selected) {
                        Box(modifier = Modifier.size(6.dp).background(Color.White, CircleShape))
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            OutlinedButton(
                onClick = onClose,
                border = BorderStroke(1.dp, HairlineLight),
                shape = CircleShape
            ) {
                Text("CLOSE MENU", style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
            }
        }
    }
}

// ============================================================================
// 8. TAB 1: HUNTER STATUS HUD
// ============================================================================
@Composable
fun StatusTab(
    profile: HunterProfile,
    onVerifyQuest: (title: String, category: String, xp: Int) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("HUNTER STATUS", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    Text(profile.getRank(), style = MaterialTheme.typography.headlineLarge, color = Color.White)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Level ${profile.level}", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text("${profile.streakDays}d Streak", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
            }
        }

        if (profile.penaltyZone) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SysRed.copy(alpha = 0.1f), RoundedCornerShape(18.dp))
                        .border(1.dp, SysRed.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(14.dp)
                ) {
                    Text("PENALTY ZONE ACTIVE", style = MaterialTheme.typography.labelSmall, color = SysRed)
                    Text("Complete any verified quest with live proof to clear penalty.", style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                }
            }
        }

        // HP & XP Bars
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(22.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(22.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Vitality (HP)", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        Text("${profile.hp} / ${profile.maxHp}", style = MaterialTheme.typography.bodySmall, color = SysGreen, fontWeight = FontWeight.SemiBold)
                    }
                    LinearProgressIndicator(
                        progress = { (profile.hp.toFloat() / profile.maxHp).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color = SysGreen,
                        trackColor = PureBlack
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val nextXp = profile.xpForNextLevel()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Experience (XP)", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        Text("${profile.xp} / $nextXp", style = MaterialTheme.typography.bodySmall, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                    LinearProgressIndicator(
                        progress = { (profile.xp.toFloat() / nextXp).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color = Color.White,
                        trackColor = PureBlack
                    )
                }
            }
        }

        // 3 Core Attributes: INT, STR, CHA
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("INT", profile.intStat, "College", SysBlue, Modifier.weight(1f))
                StatTile("STR", profile.strStat, "Physique", SysGreen, Modifier.weight(1f))
                StatTile("CHA", profile.chaStat, "Presence", Color.White, Modifier.weight(1f))
            }
        }

        // Daily Quests
        item {
            Text("DAILY QUESTS", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }

        val quests = listOf(
            Triple("50m Deep Study Gate (College)", "INT", 60),
            Triple("Complete Scheduled Workout", "STR", 65),
            Triple("Evening Screen Cutoff & Check-In", "CHA", 45)
        )
        items(quests) { (title, cat, xp) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(18.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .clickable { onVerifyQuest(title, cat, xp) }
                    .padding(15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = Color.White, fontWeight = FontWeight.Medium)
                    Text("+$xp XP • +1 $cat", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
                Text(
                    text = "PROVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .border(1.dp, HairlineLight, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun StatTile(code: String, value: Int, subtitle: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(SurfaceMatte, RoundedCornerShape(18.dp))
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Text(code, style = MaterialTheme.typography.labelSmall, color = accent)
        Text("$value", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 22.sp), color = Color.White, modifier = Modifier.padding(vertical = 2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    }
}

// ============================================================================
// 9. TAB 2: DUNGEON FOCUS GATES
// ============================================================================
@Composable
fun DungeonsTab(
    raidTitle: String,
    raidCategory: String,
    raidDurationMins: Int,
    raidRemainingSec: Int,
    raidActive: Boolean,
    onSelectPreset: (String, String, Int) -> Unit,
    onStartRaid: () -> Unit,
    onCompleteNow: () -> Unit,
    onAbandonRaid: () -> Unit
) {
    val mins = (raidRemainingSec / 60).toString().padStart(2, '0')
    val secs = (raidRemainingSec % 60).toString().padStart(2, '0')

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text("FOCUS LOCK-IN", style = MaterialTheme.typography.labelSmall, color = SysBlue)
                Text("Dungeons", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(24.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(24.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(raidTitle.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                Text(
                    text = "$mins:$secs",
                    style = TextStyle(fontFamily = SystemFontFamily, fontWeight = FontWeight.Light, fontSize = 52.sp),
                    color = Color.White
                )
                Text("Reward: +${raidDurationMins + 25} XP & +1 $raidCategory", style = MaterialTheme.typography.bodySmall, color = Color.Gray)

                if (!raidActive) {
                    Button(
                        onClick = onStartRaid,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = PureBlack)
                    ) {
                        Text("ENTER GATE & LOCK APPS", style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    Button(
                        onClick = onCompleteNow,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SysGreen, contentColor = PureBlack)
                    ) {
                        Text("FINISH & CAPTURE PROOF", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = onAbandonRaid) {
                        Text("Abandon Gate (-25 HP Penalty)", style = MaterialTheme.typography.bodySmall, color = SysRed)
                    }
                }
            }
        }

        item {
            Text("SELECT GATE", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }

        val presets = listOf(
            Triple("25m Sprint Study Gate", "INT", 25),
            Triple("50m Deep Study Gate", "INT", 50),
            Triple("45m Physique Training Gate", "STR", 45)
        )
        items(presets) { (title, cat, duration) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(16.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                    .clickable { onSelectPreset(title, cat, duration) }
                    .padding(15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("$duration mins • Attribute: $cat", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
                Text("+${duration + 25} XP", style = MaterialTheme.typography.labelSmall, color = if (cat == "STR") SysGreen else SysBlue)
            }
        }
    }
}

// ============================================================================
// 10. TAB 3: UNIT-01 ROBOT COMPANION (ANTI-DEPRESSIVE RECOVERY + COMM DRILLS)
// ============================================================================
@Composable
fun CompanionTab(
    messages: List<ChatMessage>,
    onLogMood: (Int) -> Unit,
    onSendMessage: (String, Boolean) -> Unit
) {
    var recoveryMode by remember { mutableStateOf(false) }
    var selectedMood by remember { mutableIntStateOf(4) }
    var inputText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("COMPANION AI", style = MaterialTheme.typography.labelSmall, color = SysGreen)
                Text("UNIT-01", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            }
            OutlinedButton(
                onClick = { recoveryMode = !recoveryMode },
                border = BorderStroke(1.dp, if (recoveryMode) SysGreen else HairlineLight),
                shape = CircleShape
            ) {
                Text(
                    if (recoveryMode) "RECOVERY ON" else "RECOVERY OFF",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (recoveryMode) SysGreen else Color.Gray
                )
            }
        }

        // Mood Tracker Row (1-5)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceMatte, RoundedCornerShape(16.dp))
                .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Current Mood", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { score ->
                    val active = selectedMood == score
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else PureBlack)
                            .border(1.dp, if (active) Color.White else HairlineLight, CircleShape)
                            .clickable {
                                selectedMood = score
                                if (score <= 2) recoveryMode = true
                                onLogMood(score)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$score", style = MaterialTheme.typography.bodySmall, color = if (active) PureBlack else Color.Gray, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Chat Feed
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages) { msg ->
                val isUser = msg.sender == "USER"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 285.dp)
                            .background(
                                color = when {
                                    msg.isCrisisAlert -> SysRed.copy(alpha = 0.15f)
                                    isUser -> Color.White
                                    else -> SurfaceMatte
                                },
                                shape = RoundedCornerShape(18.dp)
                            )
                            .border(
                                width = 1.dp,
                                color = if (msg.isCrisisAlert) SysRed else if (isUser) Color.White else HairlineBorder,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .padding(13.dp)
                    ) {
                        Text(
                            text = msg.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isUser) PureBlack else Color.White
                        )
                    }
                }
            }
        }

        // Input Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Talk to UNIT-01...", style = MaterialTheme.typography.bodySmall, color = Color.DarkGray) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = HairlineLight,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
            Button(
                onClick = {
                    if (inputText.isNotBlank()) {
                        onSendMessage(inputText.trim(), recoveryMode)
                        inputText = ""
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = PureBlack),
                modifier = Modifier.height(52.dp)
            ) {
                Text("SEND", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// ============================================================================
// 11. TAB 4: ARCHIVE, APP BLACKLIST & GEMINI API KEY SETUP
// ============================================================================
@Composable
fun ArchiveTab(
    context: Context,
    prefs: SystemPrefs,
    proofs: List<ProofEntry>,
    raidActive: Boolean
) {
    var blockedSet by remember { mutableStateOf(prefs.blockedPackages) }
    val installedApps = remember(blockedSet) { queryInstalledUserApps(context, blockedSet) }
    var apiKeyInput by remember { mutableStateOf(prefs.geminiApiKey) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text("SQLITE PROGRESS DB", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                Text("Archive & Shield", style = MaterialTheme.typography.headlineLarge, color = Color.White)
            }
        }

        // MIUI Accessibility & API Key Config
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(20.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("SYSTEM CONFIGURATION", style = MaterialTheme.typography.labelSmall, color = SysBlue)
                OutlinedButton(
                    onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, HairlineLight),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("1. ENABLE ACCESSIBILITY BLOCKER", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = {
                        apiKeyInput = it
                        prefs.geminiApiKey = it.trim()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Free Google AI Studio Key (UNIT-01)", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = HairlineLight,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
            }
        }

        // SHA-256 Sealed Proof History
        item {
            Text("SHA-256 SEALED PROOFS (${proofs.size})", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
        items(proofs) { entry ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(16.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${entry.dateLabel} • ${entry.category}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    Text("+${entry.xpAwarded} XP", style = MaterialTheme.typography.labelSmall, color = SysGreen)
                }
                Text(entry.title, style = MaterialTheme.typography.bodyMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(entry.note, style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                Text("SHA256: ${entry.photoHash}", style = MaterialTheme.typography.bodySmall, color = Color.DarkGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // Dynamic App Blacklist Selector
        item {
            Text("APP BLACKLIST (${blockedSet.size} BLOCKED)", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
        items(installedApps) { app ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceMatte, RoundedCornerShape(14.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(app.name, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = Color.DarkGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    text = if (app.blocked) "BLOCKED" else "ALLOWED",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (app.blocked) SysRed else Color.Gray,
                    modifier = Modifier
                        .clip(CircleShape)
                        .border(1.dp, if (app.blocked) SysRed.copy(alpha = 0.5f) else HairlineLight, CircleShape)
                        .clickable {
                            if (raidActive) {
                                Toast.makeText(context, "Anti-Cheat: Cannot edit blacklist mid-raid.", Toast.LENGTH_SHORT).show()
                                return@clickable
                            }
                            val updated = blockedSet.toMutableSet()
                            if (app.blocked) updated.remove(app.pkg) else updated.add(app.pkg)
                            blockedSet = updated
                            prefs.blockedPackages = updated
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

// ============================================================================
// 12. ZERO-CV LIVE PROOF OF WORK CAMERA OVERLAY (CAMERAX + SHA-256)
// ============================================================================
@Composable
fun ProofCameraOverlay(
    title: String,
    category: String,
    onVerified: (filePath: String, sha256: String, note: String) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var note by remember { mutableStateOf("") }
    var useFrontCamera by remember { mutableStateOf(category == "STR") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isCapturing by remember { mutableStateOf(false) }

    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
            .statusBarsPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("PROOF OF WORK", style = MaterialTheme.typography.labelSmall, color = SysBlue)
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("Live capture only — gallery uploads disabled.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 14.dp)
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, HairlineLight, RoundedCornerShape(22.dp))
        ) {
            key(useFrontCamera) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            val provider = future.get()
                            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                            val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                            try {
                                provider.unbindAll()
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                            } catch (e: Exception) {
                                errorText = "Camera error: ${e.localizedMessage}"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    }
                )
            }

            OutlinedButton(
                onClick = { useFrontCamera = !useFrontCamera },
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                shape = CircleShape,
                border = BorderStroke(1.dp, HairlineLight),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = PureBlack.copy(alpha = 0.8f))
            ) {
                Text(if (useFrontCamera) "FRONT LENS" else "REAR LENS", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("1-Line Proof Summary (Required)", style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = HairlineLight,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
            if (errorText != null) {
                Text(errorText!!, style = MaterialTheme.typography.bodySmall, color = SysRed)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HairlineLight)
                ) {
                    Text("CANCEL", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
                Button(
                    onClick = {
                        if (note.trim().length < 4) {
                            errorText = "Enter at least 4 characters summarizing your work."
                            return@Button
                        }
                        isCapturing = true
                        val dir = File(context.filesDir, "proofs").apply { mkdirs() }
                        val file = File(dir, "proof_${System.currentTimeMillis()}.jpg")
                        val options = ImageCapture.OutputFileOptions.Builder(file).build()
                        imageCapture.takePicture(
                            options,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    val sha = MessageDigest.getInstance("SHA-256")
                                        .digest(file.readBytes())
                                        .joinToString("") { "%02x".format(it) }
                                    isCapturing = false
                                    onVerified(file.absolutePath, sha, note.trim())
                                }
                                override fun onError(exc: ImageCaptureException) {
                                    isCapturing = false
                                    errorText = "Capture failed: ${exc.localizedMessage}"
                                }
                            }
                        )
                    },
                    enabled = !isCapturing,
                    modifier = Modifier.weight(2f).height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = PureBlack)
                ) {
                    Text(if (isCapturing) "SEALING SHA-256..." else "CAPTURE & VERIFY", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
