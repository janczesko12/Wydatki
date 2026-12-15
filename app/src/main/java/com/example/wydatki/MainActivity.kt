package com.example.wydatki

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import androidx.core.app.NotificationCompat
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max

data class Category(val id: String, val name: String, val emoji: String, val sort: Int = 0)
data class Expense(val id: String, val categoryId: String, val amount: Double, val description: String, val date: String, val note: String = "", val createdAt: String = "")
data class Income(val id: String, val source: String, val amount: Double, val date: String, val note: String = "")
data class ReleaseInfo(val tag: String, val apkUrl: String)

class MainActivity : FragmentActivity() {
    private lateinit var store: AppStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BackupScheduler.schedule(this)
        store = AppStore(this)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = Color(0xFFF6F8F7)) {
                    WydatkiApp(store)
                }
            }
        }
    }
}

class AppStore(context: Context, startCloud: Boolean = true) {
    private val prefs = context.getSharedPreferences("wydatki_data", Context.MODE_PRIVATE)

    companion object {
        private const val PREF_SYNC_BASE_REVISION = "sync_base_revision"
        private const val PREF_SYNC_DIRTY = "sync_dirty"
        private const val PREF_LOCAL_DATA_VERSION = "local_data_version"
        private const val PREF_SYNC_DEVICE_ID = "sync_device_id"
        private const val PREF_LAST_BACKUP_AT = "last_backup_at"
        private const val PREF_LAST_CONFLICT_BACKUP = "last_conflict_backup"
    }

    var categories by mutableStateOf(loadCategories())
        private set
    var expenses by mutableStateOf(loadExpenses())
        private set
    var incomes by mutableStateOf(loadIncomes())
        private set
    var cloudStatus by mutableStateOf("Chmura: przygotowywanie…")
        private set
    var securityPin by mutableStateOf(prefs.getString("security_pin", null))
        private set
    var biometricEnabled by mutableStateOf(prefs.getBoolean("biometric_enabled", false))
        private set

    val syncBaseRevision: Long
        get() = prefs.getLong(PREF_SYNC_BASE_REVISION, 0L)

    val syncDirty: Boolean
        get() = prefs.getBoolean(PREF_SYNC_DIRTY, false)

    val localDataVersion: Long
        get() = prefs.getLong(PREF_LOCAL_DATA_VERSION, 0L)

    val syncDeviceId: String
        get() {
            val existing = prefs.getString(PREF_SYNC_DEVICE_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val created = UUID.randomUUID().toString()
            prefs.edit { putString(PREF_SYNC_DEVICE_ID, created) }
            return created
        }

    init {
        if (startCloud) {
            FirebaseCloud.start(context, this)
        }
    }

    fun addExpense(x: Expense) {
        expenses = expenses + x; saveAll(); FirebaseCloud.push(this)
    }

    fun updateExpense(x: Expense) {
        expenses =
            expenses.map { if (it.id == x.id) x else it }; saveAll(); FirebaseCloud.push(this)
    }

    fun deleteExpense(id: String) {
        expenses = expenses.filterNot { it.id == id }; saveAll(); FirebaseCloud.push(this)
    }

    fun addIncome(x: Income) {
        incomes = incomes + x; saveAll(); FirebaseCloud.push(this)
    }

    fun updateIncome(x: Income) {
        incomes = incomes.map { if (it.id == x.id) x else it }; saveAll(); FirebaseCloud.push(this)
    }

    fun deleteIncome(id: String) {
        incomes = incomes.filterNot { it.id == id }; saveAll(); FirebaseCloud.push(this)
    }

    fun addCategory(x: Category) {
        categories = categories + x; saveAll(); FirebaseCloud.push(this)
    }

    fun updateCategory(x: Category) {
        categories = categories.map { if (it.id == x.id) x else it }; saveAll(); FirebaseCloud.push(
            this
        )
    }

    fun deleteCategory(id: String) {
        if (expenses.any { it.categoryId == id }) return
        categories = categories.filterNot { it.id == id }; saveAll(); FirebaseCloud.push(this)
    }

    fun replaceAll(
        c: List<Category>,
        e: List<Expense>,
        i: List<Income>,
        push: Boolean = false,
        markDirty: Boolean = true
    ) {
        categories = c
        expenses = e
        incomes = i
        saveAll(markDirty)
        if (push) FirebaseCloud.push(this)
    }

    fun updateCloudStatus(value: String) {
        cloudStatus = value
    }

    fun markSynced(serverRevision: Long, uploadedDataVersion: Long) {
        val currentVersion = prefs.getLong(PREF_LOCAL_DATA_VERSION, 0L)
        val stillSameData = currentVersion == uploadedDataVersion
        prefs.edit {
            putLong(PREF_SYNC_BASE_REVISION, serverRevision)
            putBoolean(PREF_SYNC_DIRTY, !stillSameData)
            putString(PREF_LAST_BACKUP_AT, currentDateTime())
        }
        cloudStatus = if (stillSameData) "Chmura: zapisano" else "Chmura: zapisano (nowe zmiany oczekują)"
    }

    fun keepLocalAndAdoptCloudRevision(serverRevision: Long) {
        prefs.edit {
            putLong(PREF_SYNC_BASE_REVISION, serverRevision)
            putBoolean(PREF_SYNC_DIRTY, true)
        }
    }

    fun saveConflictBackup(json: String) {
        prefs.edit { putString(PREF_LAST_CONFLICT_BACKUP, json) }
    }

    fun setPin(pin: String?) {
        securityPin = pin
        prefs?.edit()?.putString("security_pin", pin)?.commit()
    }

    fun setBiometric(enabled: Boolean) {
        biometricEnabled = enabled
        prefs?.edit()?.putBoolean("biometric_enabled", enabled)?.commit()
    }

    fun exportJson(): String {
        return JSONObject().apply {
            put("version", 1)
            put("categories", JSONArray().apply {
                categories.forEach {
                    put(JSONObject().apply {
                        put("id", it.id); put("name", it.name); put("emoji", it.emoji); put(
                        "sort",
                        it.sort
                    )
                    })
                }
            })
            put("expenses", JSONArray().apply {
                expenses.forEach {
                    put(JSONObject().apply {
                        put("id", it.id)
                        put("categoryId", it.categoryId)
                        put("amount", it.amount)
                        put("description", it.description)
                        put("date", it.date)
                        put("note", it.note)
                        put("createdAt", it.createdAt)
                    })
                }
            })
            put("incomes", JSONArray().apply {
                incomes.forEach {
                    put(JSONObject().apply {
                        put("id", it.id); put("source", it.source); put(
                        "amount",
                        it.amount
                    ); put("date", it.date); put("note", it.note)
                    })
                }
            })
        }.toString(2)
    }

    fun importJson(json: String): Boolean {
        return try {
            val o = JSONObject(json)
            val ca = o.getJSONArray("categories")
            val ea = o.getJSONArray("expenses")
            val ia = o.getJSONArray("incomes")
            val c = List(ca.length()) { n ->
                ca.getJSONObject(n).let {
                    Category(
                        it.getString("id"),
                        it.getString("name"),
                        it.getString("emoji"),
                        it.optInt("sort")
                    )
                }
            }
            val e = List(ea.length()) { n ->
                ea.getJSONObject(n).let {
                    Expense(
                        it.optString("id", UUID.randomUUID().toString()),
                        it.optString("categoryId", ""),
                        it.optDouble("amount", 0.0),
                        it.optString("description", ""),
                        it.optString("date", today()),
                        it.optString("note", ""),
                        it.optString("createdAt", "")
                    )
                }
            }
            val i = List(ia.length()) { n ->
                ia.getJSONObject(n).let {
                    Income(
                        it.getString("id"),
                        it.getString("source"),
                        it.getDouble("amount"),
                        it.getString("date"),
                        it.optString("note")
                    )
                }
            }

            // Import z pliku jest zmianą użytkownika, więc oznaczamy lokalny stan jako oczekujący synchronizacji.
            replaceAll(c, e, i, true, true)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun saveAll(markDirty: Boolean = true) {
        prefs.edit {
            putString("categories", categoriesJson())
            putString("expenses", expensesJson())
            putString("incomes", incomesJson())

            if (markDirty) {
                val nextVersion = prefs.getLong(PREF_LOCAL_DATA_VERSION, 0L) + 1L
                putLong(PREF_LOCAL_DATA_VERSION, nextVersion)
                putBoolean(PREF_SYNC_DIRTY, true)
            }
        }
    }

    private fun categoriesJson() = JSONArray().apply {
        categories.forEach {
            put(JSONObject().apply {
                put("id", it.id); put("name", it.name); put("emoji", it.emoji); put("sort", it.sort)
            })
        }
    }.toString()

    private fun expensesJson() = JSONArray().apply {
        expenses.forEach {
            put(JSONObject().apply {
                put("id", it.id)
                put("categoryId", it.categoryId)
                put("amount", it.amount)
                put("description", it.description)
                put("date", it.date)
                put("note", it.note)
                put("createdAt", it.createdAt)
            })
        }
    }.toString()

    private fun incomesJson() = JSONArray().apply {
        incomes.forEach {
            put(JSONObject().apply {
                put("id", it.id); put("source", it.source); put("amount", it.amount); put(
                "date",
                it.date
            ); put("note", it.note)
            })
        }
    }.toString()

    private fun loadCategories(): List<Category> {
        val raw = prefs.getString("categories", null) ?: return defaultCategories()
        return try {
            val a = JSONArray(raw); List(a.length()) { n ->
                a.getJSONObject(n).let {
                    Category(
                        it.getString("id"),
                        it.getString("name"),
                        it.getString("emoji"),
                        it.optInt("sort")
                    )
                }
            }
        } catch (_: Exception) {
            defaultCategories()
        }
    }

    private fun loadExpenses(): List<Expense> {
        val raw = prefs.getString("expenses", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw); List(a.length()) { n ->
                a.getJSONObject(n).let {
                    Expense(
                        it.optString("id", UUID.randomUUID().toString()),
                        it.optString("categoryId", ""),
                        it.optDouble("amount", 0.0),
                        it.optString("description", ""),
                        it.optString("date", today()),
                        it.optString("note", ""),
                        it.optString("createdAt", "")
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadIncomes(): List<Income> {
        val raw = prefs.getString("incomes", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw); List(a.length()) { n ->
                a.getJSONObject(n).let {
                    Income(
                        it.getString("id"),
                        it.getString("source"),
                        it.getDouble("amount"),
                        it.getString("date"),
                        it.optString("note")
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun defaultCategories() = listOf(
        Category("oplaty", "Opłaty Dom", "🏠", 0), Category("gaz", "Gaz za cały dom", "🔥", 1),
        Category("jedzenie", "Jedzenie", "🛒", 2), Category("auto", "Auto", "🚗", 3),
        Category("uroda", "Uroda", "💄", 4), Category("rozrywka", "Rozrywka", "🎮", 5),
        Category("szkola", "Szkoła", "🎓", 6), Category("dom", "Art. do domu", "🏡", 7),
        Category("franek", "Ciuchy Franek", "👕", 8), Category("janek", "Ciuchy Janek", "👕", 9),
        Category("karolina", "Ciuchy Karolina", "👗", 10), Category("praca", "Praca", "💼", 11),
        Category("prezenty", "Prezenty", "🎁", 12), Category("zdrowie", "Zdrowie", "❤️", 13),
        Category("kredyt", "Rata kredytu", "🏦", 14), Category("inne", "Inne", "📦", 15)
    )



    fun importJsonFromCloud(raw: String, serverRevision: Long = syncBaseRevision) {
        try {
            val o = JSONObject(raw)
            val ca = o.getJSONArray("categories")
            val ea = o.getJSONArray("expenses")
            val ia = o.getJSONArray("incomes")
            val cCloud = List(ca.length()) { n ->
                ca.getJSONObject(n).let {
                    Category(
                        it.getString("id"),
                        it.getString("name"),
                        it.getString("emoji"),
                        it.optInt("sort")
                    )
                }
            }
            val eCloud = List(ea.length()) { n ->
                ea.getJSONObject(n).let {
                    Expense(
                        it.optString("id", UUID.randomUUID().toString()),
                        it.optString("categoryId", ""),
                        it.optDouble("amount", 0.0),
                        it.optString("description", ""),
                        it.optString("date", today()),
                        it.optString("note", ""),
                        it.optString("createdAt", "")
                    )
                }
            }
            val iCloud = List(ia.length()) { n ->
                ia.getJSONObject(n).let {
                    Income(
                        it.getString("id"),
                        it.getString("source"),
                        it.getDouble("amount"),
                        it.getString("date"),
                        it.optString("note")
                    )
                }
            }

            // Chmurowa wersja jest traktowana jako kompletna wersja stanu.
            // Nie scalaj automatycznie starszego lokalnego stanu z nowszą chmurą.
            replaceAll(cCloud, eCloud, iCloud, false, false)
            markSynced(serverRevision, localDataVersion)
            updateCloudStatus("Chmura: zsynchronizowano")
        } catch (_: Exception) {
            updateCloudStatus("Chmura: nieprawidłowe dane")
        }
    }
}

@SuppressLint("StaticFieldLeak")
object FirebaseCloud {
    private var db: FirebaseFirestore? = null
    private var auth: FirebaseAuth? = null
    private var store: WeakReference<AppStore>? = null
    private var ready = false

    fun start(context: Context, appStore: AppStore) {
        store = WeakReference(appStore)
        BackupScheduler.schedule(context)

        try {
            val appContext = context.applicationContext
            val app = FirebaseApp.getApps(appContext).firstOrNull()
                ?: FirebaseApp.initializeApp(appContext)

            if (app == null) {
                appStore.updateCloudStatus("Chmura: błąd Firebase")
                return
            }

            auth = FirebaseAuth.getInstance(app)
            db = FirebaseFirestore.getInstance(app)

            if (auth?.currentUser != null) {
                signInReady()
            } else {
                appStore.updateCloudStatus("Chmura: zaloguj się")
            }
        } catch (e: Exception) {
            appStore.updateCloudStatus("Chmura: błąd konfiguracji")
        }
    }

    private fun signInReady() {
        ready = true
        store?.get()?.updateCloudStatus("Chmura: połączona")
        pull()
    }

    fun login(email: String, password: String, onResult: (Boolean, String) -> Unit) {
        if (email.isBlank() || password.isBlank()) {
            onResult(false, "Podaj e-mail i hasło.")
            return
        }

        val a = auth ?: run { onResult(false, "Firebase nie jest skonfigurowany."); return }
        a.signInWithEmailAndPassword(email.trim(), password).addOnCompleteListener { task ->
            if (task.isSuccessful) {
                ready = true
                store?.get()?.updateCloudStatus("Chmura: połączona")
                pull()
                onResult(true, "Zalogowano.")
            } else onResult(
                false,
                task.exception?.localizedMessage ?: "Nie udało się zalogować."
            )
        }
    }

    fun register(email: String, password: String, onResult: (Boolean, String) -> Unit) {
        val cleanEmail = email.trim()

        if (cleanEmail.isBlank()) {
            onResult(false, "Podaj adres e-mail.")
            return
        }

        if (password.isBlank()) {
            onResult(false, "Podaj hasło.")
            return
        }

        if (password.length < 6) {
            onResult(false, "Hasło musi mieć co najmniej 6 znaków.")
            return
        }

        val a = auth
        if (a == null) {
            onResult(false, "Firebase nie jest jeszcze gotowy.")
            return
        }

        try {
            a.createUserWithEmailAndPassword(cleanEmail, password)
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        ready = true
                        store?.get()?.updateCloudStatus("Chmura: połączona")
                        pull()
                        onResult(true, "Konto utworzone.")
                    } else {
                        onResult(
                            false,
                            task.exception?.localizedMessage
                                ?: "Nie udało się utworzyć konta."
                        )
                    }
                }
        } catch (e: Exception) {
            onResult(false, e.localizedMessage ?: "Nie udało się utworzyć konta.")
        }
    }

    fun logout() {
        auth?.signOut()
        ready = false
        store?.get()?.let {
            it.replaceAll(emptyList(), emptyList(), emptyList(), false)
            it.updateCloudStatus("Chmura: wylogowano")
        }
    }

    fun isConfigured() = auth != null && db != null
    fun isLoggedIn() = auth?.currentUser != null

    suspend fun backupBeforeUpdate(s: AppStore, json: String): Boolean {
        val user = auth?.currentUser ?: return true
        val firestore = db ?: return false
        if (!ready) return false

        return try {
            val root = firestore.collection("wydatki").document(user.uid)
            val snapshotVersion = s.localDataVersion

            val result = Tasks.await(
                firestore.runTransaction { transaction ->
                    val current = transaction.get(root)
                    val cloudRevision = current.getLong("revision") ?: 0L
                    val newRevision = cloudRevision + 1L

                    val payload = hashMapOf<String, Any>(
                        "data" to json,
                        "revision" to newRevision,
                        "writerDeviceId" to s.syncDeviceId,
                        "writerDataVersion" to snapshotVersion,
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "backupReason" to "before_app_update"
                    )

                    transaction.set(root, payload)
                    mapOf<String, Any>(
                        "revision" to newRevision
                    )
                },
                30,
                java.util.concurrent.TimeUnit.SECONDS
            )

            val revision = (result["revision"] as? Long) ?: 0L
            s.markSynced(revision, snapshotVersion)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun push(s: AppStore) {
        if (!ready) return
        val user = auth?.currentUser ?: return
        val firestore = db ?: return
        val root = firestore.collection("wydatki").document(user.uid)
        val snapshotJson = s.exportJson()
        val snapshotVersion = s.localDataVersion

        firestore.runTransaction { transaction ->
            val current = transaction.get(root)
            val cloudRevision = current.getLong("revision") ?: 0L
            val baseRevision = s.syncBaseRevision

            val hasRevision = current.contains("revision")

            // Stary dokument bez rewizji jest traktowany ostrożnie.
            if (current.exists() && !hasRevision) {
                return@runTransaction mapOf<String, Any>(
                    "result" to "legacy",
                    "revision" to 0L,
                    "data" to (current.getString("data") ?: "")
                )
            }

            if (current.exists() && s.syncDirty && cloudRevision != baseRevision) {
                val cloudWriter = current.getString("writerDeviceId")
                val cloudDataVersion = current.getLong("writerDataVersion") ?: 0L
                val currentLocalVersion = s.localDataVersion

                // Gdy to wcześniejszy zapis z tego samego urządzenia, a lokalnie
                // istnieje jeszcze nowsza wersja, bezpiecznie ponów wysyłkę lokalnych danych.
                if (cloudWriter == s.syncDeviceId && cloudDataVersion < currentLocalVersion) {
                    return@runTransaction mapOf<String, Any>(
                        "result" to "local_newer",
                        "revision" to cloudRevision
                    )
                }

                return@runTransaction mapOf<String, Any>(
                    "result" to "conflict",
                    "revision" to cloudRevision,
                    "data" to (current.getString("data") ?: "")
                )
            }

            val newRevision = cloudRevision + 1L
            val payload = hashMapOf<String, Any>(
                "data" to snapshotJson,
                "revision" to newRevision,
                "writerDeviceId" to s.syncDeviceId,
                "writerDataVersion" to snapshotVersion,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            transaction.set(root, payload)
            mapOf<String, Any>("result" to "uploaded", "revision" to newRevision)
        }.addOnSuccessListener { result ->
            if (result["result"] == "local_newer") {
                val cloudRevision = (result["revision"] as? Long) ?: 0L
                s.keepLocalAndAdoptCloudRevision(cloudRevision)
                s.updateCloudStatus("Chmura: ponawiam zapis nowszych danych…")
                push(s)
            } else if (result["result"] == "conflict" || result["result"] == "legacy") {
                val cloudRevision = (result["revision"] as? Long) ?: 0L
                val cloudJson = result["data"] as? String ?: ""
                s.saveConflictBackup(snapshotJson)
                if (cloudJson.isNotBlank()) {
                    s.importJsonFromCloud(cloudJson, if (cloudRevision > 0L) cloudRevision else 1L)
                    if (result["result"] == "legacy") {
                        migrateLegacyDocument(user.uid, cloudJson)
                    }
                }
                s.updateCloudStatus("Chmura: konflikt — zachowano nowszą wersję")
            } else {
                val revision = (result["revision"] as? Long) ?: 0L
                s.markSynced(revision, snapshotVersion)
            }
        }.addOnFailureListener { s.updateCloudStatus("Chmura: błąd zapisu") }
    }

    private fun migrateLegacyDocument(uid: String, json: String) {
        val firestore = db ?: return
        val root = firestore.collection("wydatki").document(uid)
        val payload = hashMapOf<String, Any>(
            "data" to json,
            "revision" to 1L,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        root.set(payload)
    }

    private fun pull() {
        val s = store?.get() ?: return
        val user = auth?.currentUser ?: return
        db?.collection("wydatki")?.document(user.uid)?.get()
            ?.addOnSuccessListener { doc ->
                val raw = doc.getString("data")
                val cloudRevision = doc.getLong("revision") ?: 0L

                if (!doc.exists() || raw.isNullOrBlank()) {
                    push(s)
                    return@addOnSuccessListener
                }

                if (!doc.contains("revision")) {
                    // Migracja starego dokumentu: najpierw zachowaj lokalny stan,
                    // potem przyjmij istniejącą wersję chmurową i dopiero ją oznacz rewizją.
                    if (s.syncDirty) s.saveConflictBackup(s.exportJson())
                    s.importJsonFromCloud(raw, 1L)
                    migrateLegacyDocument(user.uid, raw)
                    s.updateCloudStatus("Chmura: zsynchronizowano (migracja)")
                } else if (s.syncDirty && s.syncBaseRevision != cloudRevision) {
                    s.saveConflictBackup(s.exportJson())
                    s.importJsonFromCloud(raw, cloudRevision)
                    s.updateCloudStatus("Chmura: konflikt — zachowano nowszą wersję")
                } else if (!s.syncDirty && s.syncBaseRevision != cloudRevision) {
                    s.importJsonFromCloud(raw, cloudRevision)
                } else if (s.syncDirty) {
                    push(s)
                } else {
                    // Nadal wykonujemy synchronizację, więc okresowy backup będzie mógł
                    // podbić rewizję, ale tylko gdy nikt nie zmienił dokumentu po drodze.
                    push(s)
                }
            }
            ?.addOnFailureListener { s.updateCloudStatus("Chmura: błąd odczytu") }
    }
}


private const val AUTO_JSON_BACKUP_NAME = "Wydatki-auto-backup.json"
private const val AUTO_JSON_BACKUP_FOLDER = "Wydatki"

private fun saveJsonToDownloads(
    context: Context,
    json: String,
    fileName: String
): Boolean {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val downloads =
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativePath =
                "${Environment.DIRECTORY_DOWNLOADS}/$AUTO_JSON_BACKUP_FOLDER/"

            var fileUri: Uri? = null

            resolver.query(
                downloads,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(fileName, relativePath),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(
                        cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    )
                    fileUri = Uri.withAppendedPath(downloads, id.toString())
                }
            }

            if (fileUri == null) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                fileUri = resolver.insert(downloads, values)
            }

            val uri = fileUri ?: return false

            resolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(json.toByteArray(Charsets.UTF_8))
                output.flush()
            } ?: return false

            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, values, null, null)
            true
        } else {
            val baseDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.FROYO) {
                context.getExternalFilesDir("Documents") ?: context.filesDir
            } else {
                context.filesDir
            }
            val dir = File(baseDir, AUTO_JSON_BACKUP_FOLDER)
            if (!dir.exists()) dir.mkdirs()

            File(dir, fileName).writeText(json, Charsets.UTF_8)
            true
        }
    } catch (_: Exception) {
        false
    }
}

private fun saveAutomaticJsonBackup(context: Context, json: String): Boolean {
    val ok = saveJsonToDownloads(context, json, AUTO_JSON_BACKUP_NAME)

    if (ok) {
        context.getSharedPreferences("wydatki_data", Context.MODE_PRIVATE)
            .edit()
            .putString("last_local_json_backup_at", currentDateTime())
            .commit()
    }

    return ok
}

private fun savePreUpdateJsonBackup(
    context: Context,
    json: String,
    versionTag: String
): Boolean {
    val safeTag = versionTag.replace(Regex("[^A-Za-z0-9._-]"), "_")
    val fileName = "Wydatki-przed-aktualizacja-$safeTag.json"

    val ok = saveJsonToDownloads(context, json, fileName)

    if (ok) {
        context.getSharedPreferences("wydatki_data", Context.MODE_PRIVATE)
            .edit()
            .putString("last_pre_update_backup_at", currentDateTime())
            .putString("last_pre_update_backup_file", fileName)
            .commit()
    }

    return ok
}


private const val FIRESTORE_BACKUP_WORK_NAME = "wydatki_firestore_backup_30m"

object BackupScheduler {
    fun schedule(context: Context) {
        // Brak wymogu sieci: lokalna kopia JSON ma powstawać także offline.
        // Sam zapis do Firebase zostanie ponowiony przez WorkManager po błędzie sieci.
        val request = PeriodicWorkRequestBuilder<FirestoreBackupWorker>(
            30L * 60L,
            java.util.concurrent.TimeUnit.SECONDS
        )
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            FIRESTORE_BACKUP_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}

class FirestoreBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        return try {
            val context = applicationContext

            // Co każde uruchomienie WorkManagera wykonywany jest pełny eksport
            // aktualnych lokalnych danych aplikacji.
            // Najpierw zapisujemy kopię JSON na telefonie, niezależnie od logowania Firebase.
            val store = AppStore(context, startCloud = false)
            val json = store.exportJson()
            saveAutomaticJsonBackup(context, json)

            val firebaseApp = FirebaseApp.getApps(context).firstOrNull()
                ?: FirebaseApp.initializeApp(context)
                ?: return Result.success()

            val auth = FirebaseAuth.getInstance(firebaseApp)
            val user = auth.currentUser ?: return Result.success()

            val db = FirebaseFirestore.getInstance(firebaseApp)
            val snapshotVersion = store.localDataVersion
            val document = db.collection("wydatki").document(user.uid)

            val result = Tasks.await(
                db.runTransaction { transaction ->
                    val current = transaction.get(document)
                    val cloudRevision = current.getLong("revision") ?: 0L
                    val baseRevision = store.syncBaseRevision
                    val hasRevision = current.contains("revision")

                    if (current.exists() && !hasRevision) {
                        return@runTransaction mapOf<String, Any>(
                            "result" to "legacy",
                            "revision" to 0L,
                            "data" to (current.getString("data") ?: "")
                        )
                    }

                    if (current.exists() && store.syncDirty && cloudRevision != baseRevision) {
                        val cloudWriter = current.getString("writerDeviceId")
                        val cloudDataVersion = current.getLong("writerDataVersion") ?: 0L
                        val currentLocalVersion = store.localDataVersion

                        if (cloudWriter == store.syncDeviceId && cloudDataVersion < currentLocalVersion) {
                            return@runTransaction mapOf<String, Any>(
                                "result" to "local_newer",
                                "revision" to cloudRevision
                            )
                        }

                        return@runTransaction mapOf<String, Any>(
                            "result" to "conflict",
                            "revision" to cloudRevision,
                            "data" to (current.getString("data") ?: "")
                        )
                    }

                    val newRevision = cloudRevision + 1L
                    val payload = hashMapOf<String, Any>(
                        "data" to json,
                        "revision" to newRevision,
                        "writerDeviceId" to store.syncDeviceId,
                        "writerDataVersion" to snapshotVersion,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    transaction.set(document, payload)
                    mapOf<String, Any>("result" to "uploaded", "revision" to newRevision)
                },
                30,
                java.util.concurrent.TimeUnit.SECONDS
            )

            if (result["result"] == "local_newer") {
                val cloudRevision = (result["revision"] as? Long) ?: 0L
                store.keepLocalAndAdoptCloudRevision(cloudRevision)
                Result.retry()
            } else if (result["result"] == "conflict" || result["result"] == "legacy") {
                val cloudRevision = (result["revision"] as? Long) ?: 0L
                val cloudJson = result["data"] as? String ?: ""
                store.saveConflictBackup(json)
                if (cloudJson.isNotBlank()) {
                    store.importJsonFromCloud(cloudJson, if (cloudRevision > 0L) cloudRevision else 1L)
                    if (result["result"] == "legacy") {
                        val payload = hashMapOf<String, Any>(
                            "data" to cloudJson,
                            "revision" to 1L,
                            "writerDeviceId" to store.syncDeviceId,
                            "writerDataVersion" to store.localDataVersion,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        Tasks.await(document.set(payload), 30, java.util.concurrent.TimeUnit.SECONDS)
                    }
                }
                store.updateCloudStatus("Chmura: konflikt — zachowano nowszą wersję")
                Result.success()
            } else {
                val revision = (result["revision"] as? Long) ?: 0L
                store.markSynced(revision, snapshotVersion)
                Result.success()
            }
        } catch (_: Exception) {
            // Przy błędzie sieci/Firebase dane lokalne pozostają bez zmian,
            // a WorkManager ponowi próbę.
            Result.retry()
        }
    }
}

fun authenticateBiometric(activity: FragmentActivity, onSuccess: () -> Unit) {
    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(activity, executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }
        })

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Logowanie")
        .setSubtitle("Użyj biometrii, aby uzyskać dostęp")
        .setNegativeButtonText("Użyj PINu")
        .build()

    try {
        biometricPrompt.authenticate(promptInfo)
    } catch (_: Exception) {
    }
}

@Composable
fun SecurityScreen(store: AppStore, onUnlocked: () -> Unit) {
    var pinInput by remember { mutableStateOf("") }
    val context = LocalContext.current.findActivity()

    LaunchedEffect(Unit) {
        if (store.biometricEnabled && context != null) {
            authenticateBiometric(context) { onUnlocked() }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.Lock,
            null,
            Modifier.size(64.dp),
            tint = Color(0xFF278B68)
        )
        Spacer(Modifier.height(24.dp))
        Text(
            "Wprowadź PIN",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF263238)
        )
        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(4) { index ->
                Box(
                    Modifier
                        .size(16.dp)
                        .background(
                            if (index < pinInput.length) Color(0xFF278B68) else Color(0xFFE0E0E0),
                            CircleShape
                        )
                )
            }
        }

        Spacer(Modifier.height(48.dp))

        val numbers = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "DEL")
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            numbers.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    row.forEach { num ->
                        if (num.isEmpty()) {
                            if (store.biometricEnabled) {
                                IconButton(
                                    onClick = { context?.let { authenticateBiometric(it) { onUnlocked() } } },
                                    modifier = Modifier.size(64.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Fingerprint,
                                        null,
                                        Modifier.size(40.dp),
                                        tint = Color(0xFF278B68)
                                    )
                                }
                            } else {
                                Spacer(Modifier.size(64.dp))
                            }
                        } else {
                            Box(
                                Modifier
                                    .size(64.dp)
                                    .background(Color(0xFFF5F7F6), CircleShape)
                                    .clickable {
                                        if (num == "DEL") {
                                            if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                                        } else if (pinInput.length < 4) {
                                            pinInput += num
                                            if (pinInput.length == 4) {
                                                if (pinInput == store.securityPin) onUnlocked()
                                                else pinInput = ""
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (num == "DEL") Icon(Icons.Default.Backspace, null, tint = Color(0xFF546E7A))
                                else Text(
                                    num,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF263238)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun WydatkiApp(store: AppStore) {
    if (isBetaBuild()) {
        BetaAccessGate { WydatkiMainApp(store) }
    } else {
        WydatkiMainApp(store)
    }
}

@Composable
private fun WydatkiMainApp(store: AppStore) {
    var isLocked by remember { mutableStateOf(store.securityPin != null) }

    if (isLocked) {
        SecurityScreen(store) { isLocked = false }
        return
    }

    var screen by remember { mutableStateOf("dashboard") }
    var selected by remember { mutableStateOf<Category?>(null) }
    var month by remember { mutableStateOf(currentMonth()) }
    // Zachowuje dokładną pozycję przewinięcia pulpitu po wejściu do kategorii i powrocie.
    val dashboardListState = rememberLazyListState()

    // Pozycje list są trzymane poza ekranami, dzięki czemu scroll jest zachowany.
    val categoryListStates = remember { mutableMapOf<String, LazyListState>() }
    val expensesListState = remember { LazyListState() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var availableBetaRelease by remember { mutableStateOf<BetaRelease?>(null) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf(0) }
    var updateError by remember { mutableStateOf("") }

    // Dostępna aktualizacja jest obsługiwana bezpośrednio w aplikacji.
    // Nie otwieramy strony GitHub w przeglądarce.

    LaunchedEffect(Unit) {
        if (isBetaBuild()) {
            // Prywatny kanał TEST sprawdza metadane i APK w Firebase Storage.
            checkBetaLatestRelease { release ->
                if (release != null && release.versionCode > BuildConfig.VERSION_CODE) {
                    scope.launch {
                        val backupJson = store.exportJson()
                        savePreUpdateJsonBackup(context, backupJson, release.versionName)
                        saveAutomaticJsonBackup(context, backupJson)

                        withContext(Dispatchers.IO) {
                            FirebaseCloud.backupBeforeUpdate(store, backupJson)
                        }

                        availableBetaRelease = release
                        showUpdateNotification(context, release.versionName)
                    }
                }
            }
        } else {
            // Kanał PUBLIC nadal korzysta z GitHub Releases.
            withContext(Dispatchers.IO) {
                try {
                    val release = GithubUpdater.check(context)
                    if (release != null) {
                        val backupJson = store.exportJson()

                        // ZAWSZE wykonaj kopię przed pokazaniem aktualizacji.
                        // Lokalna kopia jest niezależna od Firebase i powstaje nawet offline.
                        savePreUpdateJsonBackup(context, backupJson, release.tag)
                        saveAutomaticJsonBackup(context, backupJson)

                        // Jeżeli użytkownik jest zalogowany, dopisz pełną kopię także do Firestore.
                        // Czekamy na zakończenie zapisu, zanim pokażemy ekran aktualizacji.
                        withContext(Dispatchers.IO) {
                            FirebaseCloud.backupBeforeUpdate(store, backupJson)
                        }

                        withContext(Dispatchers.Main) {
                            availableRelease = release
                            showUpdateNotification(context, release.tag)
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    val selectedTab = when (screen) {
        "expenses" -> "expenses"
        "income" -> "income"
        "settings" -> "settings"
        else -> "dashboard"
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFF6F8F7))) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (screen) {
                "dashboard" -> DashboardScreen(
                    store,
                    month,
                    { month = it },
                    { selected = it; screen = "category" },
                    { screen = it },
                    dashboardListState
                )

                "category" -> selected?.let {
                    val stateKey = "${it.id}|$month"
                    val categoryListState = categoryListStates.getOrPut(stateKey) {
                        LazyListState()
                    }

                    CategoryScreen(
                        store,
                        it,
                        month,
                        categoryListState
                    ) { screen = "dashboard" }
                }

                "expenses" -> ExpensesScreen(
                    store,
                    month,
                    expensesListState
                ) { screen = "dashboard" }
                "income" -> IncomeScreen(store, month) { screen = "dashboard" }
                "stats" -> StatisticsScreen(store, month, { month = it }) { screen = "dashboard" }
                "search" -> SearchScreen(store) { screen = "dashboard" }
                "settings" -> SettingsScreen(store) { screen = "dashboard" }
            }
        }

        // Stała nawigacja — widoczna również wewnątrz Wydatków,
        // Dochodów, Statystyk, Wyszukiwania i Ustawień.
        BottomBar({ screen = it }, selectedTab)
    }

    // Ekran aktualizacji pojawia się przed uruchomieniem instalatora Androida.
    availableRelease?.let { release ->
        AlertDialog(
            onDismissRequest = {
                if (!updateDownloading) availableRelease = null
            },
            title = { Text("🚀 Nowa wersja dostępna") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dostępna jest nowa wersja aplikacji Wydatki.")
                    Text(
                        "Wersja ${release.tag}",
                        fontWeight = FontWeight.Bold
                    )
                    if (updateError.isNotBlank()) {
                        Text(updateError, color = Color.Red, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !updateDownloading,
                    onClick = {
                        updateDownloading = true
                        updateProgress = 0
                        updateError = ""

                        scope.launch {
                            val success = GithubUpdater.downloadAndInstall(
                                context,
                                release,
                                onProgress = { updateProgress = it }
                            )

                            updateDownloading = false

                            if (success) {
                                availableRelease = null
                            } else {
                                updateError = "Nie udało się pobrać aktualizacji."
                            }
                        }
                    }
                ) {
                    Text(if (updateDownloading) "POBIERANIE…" else "AKTUALIZUJ")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !updateDownloading,
                    onClick = { availableRelease = null }
                ) {
                    Text("PÓŹNIEJ")
                }
            }
        )
    }

    availableBetaRelease?.let { release ->
        AlertDialog(
            onDismissRequest = { availableBetaRelease = null },
            title = { Text("🧪 Aktualizacja TEST") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dostępna jest nowa prywatna wersja aplikacji Wydatki.")
                    Text("Obecna: ${BuildConfig.VERSION_NAME}")
                    Text(
                        "Nowa: ${release.versionName}",
                        fontWeight = FontWeight.Bold
                    )
                    Text("APK jest pobierany z Firebase Storage po ponownym sprawdzeniu uprawnień testera.")
                }
            },
            confirmButton = {
                Button(onClick = {
                    availableBetaRelease = null
                    installBetaRelease(context, release)
                }) {
                    Text("POBIERZ I ZAINSTALUJ")
                }
            },
            dismissButton = {
                TextButton(onClick = { availableBetaRelease = null }) {
                    Text("PÓŹNIEJ")
                }
            }
        )
    }

    if (updateDownloading) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Pobieranie aktualizacji") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Text(
                        "$updateProgress%",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    LinearProgressIndicator(
                        progress = { updateProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Pobieram nową wersję aplikacji…",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }
            },
            confirmButton = {}
        )
    }
}

fun currentMonth() = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
fun monthOf(date: String) = date.take(7)
fun monthLabel(month: String): String {
    val names = listOf(
        "STYCZEŃ",
        "LUTY",
        "MARZEC",
        "KWIECIEŃ",
        "MAJ",
        "CZERWIEC",
        "LIPIEC",
        "SIERPIEŃ",
        "WRZESIEŃ",
        "PAŹDZIERNIK",
        "LISTOPAD",
        "GRUDZIEŃ"
    )
    return "${names[month.substring(5, 7).toInt() - 1]} ${month.substring(0, 4)}"
}

fun shiftMonth(month: String, d: Int): String {
    val c = Calendar.getInstance(); c.set(
        month.substring(0, 4).toInt(),
        month.substring(5, 7).toInt() - 1,
        1
    ); c.add(Calendar.MONTH, d)
    return SimpleDateFormat("yyyy-MM", Locale.US).format(c.time)
}

fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
fun currentDateTime() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
fun money(v: Double) = String.format(Locale.forLanguageTag("pl-PL"), "%.2f zł", v)

fun formatExpenseDate(e: Expense): String {
    val dateStr = e.date.ifBlank { e.createdAt.take(10) }
    val timeStr = e.createdAt.split(" ").getOrNull(1) ?: ""
    return when {
        dateStr.isNotBlank() && timeStr.isNotBlank() -> "$dateStr $timeStr"
        dateStr.isNotBlank() -> dateStr
        e.createdAt.isNotBlank() -> e.createdAt
        else -> "Brak daty"
    }
}

@Composable
fun DashboardScreen(
    store: AppStore,
    month: String,
    setMonth: (String) -> Unit,
    category: (Category) -> Unit,
    tab: (String) -> Unit,
    listState: LazyListState
) {
    val ex = store.expenses.filter { monthOf(it.date) == month }
    val inc = store.incomes.filter { monthOf(it.date) == month }
    val income = inc.sumOf { it.amount }
    val expenses = ex.sumOf { it.amount }
    Scaffold(
        containerColor = Color(0xFFF6F8F7)) { p ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                MonthHeader(month, setMonth)
                SummarySection(
                    income,
                    expenses,
                    income - expenses,
                    onIncomeClick = { tab("income") },
                    onExpensesClick = { tab("expenses") }
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickButton("🔎", "Szukaj") { tab("search") }
                    QuickButton("📊", "Statystyki") { tab("stats") }
                }
                Spacer(Modifier.height(8.dp)); Text(
                "WYDATKI WG KATEGORII",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = Color(0xFF455A64)
            )
            }
            itemsIndexed(store.categories, key = { _, c -> c.id }) { index, c ->
                PortfolioReveal(index) {
                    CategoryCard(
                        c,
                        ex.filter { it.categoryId == c.id }.sumOf { it.amount }) { category(c) }
                }
            }
        }
    }
}

@Composable
fun androidx.compose.foundation.layout.RowScope.QuickButton(icon: String, text: String, onClick: () -> Unit) {
    Card(
        Modifier.weight(1f).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(Color.White),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(icon); Spacer(Modifier.width(6.dp)); Text(
            text,
            fontWeight = FontWeight.SemiBold
        )
        }
    }
}

@Composable
fun MonthHeader(month: String, set: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton({ set(shiftMonth(month, -1)) }) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                "Poprzedni"
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                monthLabel(month),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            ); Text("Miesiąc", fontSize = 12.sp, color = Color.Gray)
        }
        IconButton({ set(shiftMonth(month, 1)) }) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForwardIos,
                "Następny"
            )
        }
    }
}

@Composable
fun SummarySection(
    income: Double,
    expenses: Double,
    remaining: Double,
    onIncomeClick: (() -> Unit)? = null,
    onExpensesClick: (() -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryCard(
            Modifier.weight(1f),
            "DOCHÓD",
            income,
            Color(0xFFE2F4E9),
            Color(0xFF087443),
            onClick = onIncomeClick
        )
        SummaryCard(
            Modifier.weight(1f),
            "WYDATKI",
            expenses,
            Color(0xFFFCE7E5),
            Color(0xFFC62828),
            onClick = onExpensesClick
        )
    }
    Spacer(Modifier.height(8.dp)); SummaryCard(
        Modifier.fillMaxWidth(),
        "POZOSTAŁO PIENIĘDZY",
        remaining,
        Color(0xFFE5F1F8),
        Color(0xFF156082)
    )
}

@Composable
fun SummaryCard(
    modifier: Modifier,
    title: String,
    amount: Double,
    bg: Color,
    fg: Color,
    onClick: (() -> Unit)? = null
) {
    Card(
        if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(bg)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = fg); Text(
            money(
                amount
            ), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = fg
        )
        }
    }
}

@Composable
fun PortfolioReveal(index: Int = 0, content: @Composable () -> Unit) {
    // Bez animacji — element pojawia się natychmiast.
    Box(
        Modifier.fillMaxWidth()
    ) {
        content()
    }
}

@Composable
fun CategoryCard(c: Category, amount: Double, onClick: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(Color.White)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.emoji,
                    fontSize = 22.sp
                ); Spacer(Modifier.width(10.dp)); Text(c.name, Modifier.weight(1f)); Text(
                money(
                    amount
                ), fontWeight = FontWeight.SemiBold
            ); Icon(
                Icons.AutoMirrored.Filled.ArrowForwardIos,
                "Otwórz",
                Modifier.size(15.dp),
                tint = Color.Gray
            )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(
    store: AppStore,
    c: Category,
    month: String,
    listState: LazyListState,
    back: () -> Unit
) {
    var dialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Expense?>(null) }
    val list = store.expenses.filter { it.categoryId == c.id && monthOf(it.date) == month }
        .sortedByDescending { it.createdAt.ifBlank { it.date } }
    val totalSpent = list.sumOf { it.amount }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${c.emoji}  ${c.name}") },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") } })
        },
        floatingActionButton = {
            FloatingActionButton(
                { editing = null; dialog = true },
                containerColor = Color(0xFF278B68)
            ) { Icon(Icons.Default.Add, "Dodaj", tint = Color.White) }
        }) { p ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(p).padding(16.dp),
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
            }
            if (list.isEmpty()) item { Empty("Brak wydatków w tej kategorii.") }
            itemsIndexed(list, key = { _, e -> e.id }) { index, e ->
                PortfolioReveal(index) {
                    ExpenseCard(e,
                        { editing = e; dialog = true },
                        { store.deleteExpense(e.id) })
                }
            }
        }
    }
    if (dialog) ExpenseDialog(
        c,
        month,
        editing,
        {
            dialog = false
        }) {
        if (editing == null) store.addExpense(it) else store.updateExpense(it); dialog = false
    }
}

@Composable
fun CategoryMetricRow(label: String, value: String, subtitle: String? = null) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp, color = Color(0xFF455A64))
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = Color.Gray,
                    maxLines = 1
                )
            }
        }
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF263238)
        )
    }
}

@Composable
fun ExpenseCard(e: Expense, edit: () -> Unit, delete: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(Color.White)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    e.description.ifBlank { "Wydatek" },
                    fontWeight = FontWeight.SemiBold
                ); Text(
                formatExpenseDate(e),
                fontSize = 12.sp,
                color = Color.Gray
            ); if (e.note.isNotBlank()) Text(e.note, fontSize = 12.sp, color = Color.Gray)
            }
            Text(
                money(e.amount),
                fontWeight = FontWeight.Bold
            ); IconButton(edit) {
            Icon(
                Icons.Default.Edit,
                "Edytuj"
            )
        }; IconButton(delete) { Icon(Icons.Default.Delete, "Usuń", tint = Color(0xFFC62828)) }
        }
    }
}

@Composable
fun ExpenseDialog(
    c: Category,
    month: String,
    initial: Expense?,
    dismiss: () -> Unit,
    save: (Expense) -> Unit
) {
    var amount by remember {
        mutableStateOf(
            initial?.amount?.toString()?.replace('.', ',') ?: ""
        )
    }
    var desc by remember { mutableStateOf(initial?.description ?: "") }
    var date by remember {
        mutableStateOf(initial?.date ?: today())
    }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var error by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (initial == null) "Dodaj wydatek" else "Edytuj wydatek") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    amount,
                    { amount = it },
                    label = { Text("Kwota") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    desc,
                    { desc = it },
                    label = { Text("Opis") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    date,
                    { date = it },
                    label = { Text("Data") },
                    singleLine = true,
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth().clickable { showDatePicker = true },
                    trailingIcon = {
                        IconButton({ showDatePicker = true }) {
                            Icon(Icons.Default.CalendarMonth, null)
                        }
                    },
                    enabled = false,
                    colors = OutlinedTextFieldDefaults.colors(
                        disabledTextColor = Color.Black,
                        disabledBorderColor = Color.LightGray,
                        disabledLabelColor = Color.Gray,
                        disabledTrailingIconColor = Color(0xFF278B68)
                    )
                )
                OutlinedTextField(
                    note,
                    { note = it },
                    label = { Text("Notatka") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                ); if (error.isNotBlank()) Text(error, color = Color.Red, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton({
                val n =
                    amount.replace(',', '.').toDoubleOrNull(); if (n == null || n <= 0) error =
                "Podaj poprawną kwotę." else if (desc.isBlank()) error =
                "Podaj opis." else {
                val now = currentDateTime()
                save(
                    Expense(
                        initial?.id ?: UUID.randomUUID().toString(),
                        c.id,
                        n,
                        desc.trim(),
                        date.trim(),
                        note.trim(),
                        if (initial == null) now else initial.createdAt.ifBlank { now }
                    )
                )
            }
            }) { Text("ZAPISZ") }
        },
        dismissButton = { TextButton(dismiss) { Text("ANULUJ") } })

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let {
                        date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it))
                    }
                    showDatePicker = false
                }) { Text("OK") }
            }
        ) {
            DatePicker(state)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpensesScreen(
    store: AppStore,
    month: String,
    listState: LazyListState,
    back: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Expense?>(null) }
    val list = store.expenses.filter {
        monthOf(it.date) == month && (query.isBlank() || it.description.contains(
            query,
            true
        ) || it.note.contains(query, true))
    }.sortedByDescending { it.createdAt.ifBlank { it.date } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("WYDATKI • ${monthLabel(month)}") },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") } })
        },
        floatingActionButton = {
            FloatingActionButton(
                { editing = null; dialog = true },
                containerColor = Color(0xFF278B68)
            ) { Icon(Icons.Default.Add, "Dodaj", tint = Color.White) }
        }) { p ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(p).padding(16.dp),
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    query,
                    { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Szukaj") },
                    singleLine = true
                )
            }
            itemsIndexed(list, key = { _, e -> e.id }) { index, e ->
                PortfolioReveal(index) {
                    ExpenseCard(e,
                        { editing = e; dialog = true },
                        { store.deleteExpense(e.id) })
                }
            }; if (list.isEmpty()) item { Empty("Brak wydatków.") }
        }
    }
    if (dialog) {
        val c = store.categories.firstOrNull { it.id == editing?.categoryId }
            ?: store.categories.first(); ExpenseDialog(
            c,
            month,
            editing,
            { dialog = false }) {
            if (editing == null) store.addExpense(it) else store.updateExpense(it); dialog =
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatisticsScreen(store: AppStore, month: String, setMonth: (String) -> Unit, back: () -> Unit) {
    var viewMode by remember { mutableStateOf("year") } // "year" or "period"
    var selectedYear by remember { mutableIntStateOf(month.substring(0, 4).toInt()) }
    var selectedCategoryId by remember { mutableStateOf("all") }
    var categoryMenuExpanded by remember { mutableStateOf(false) }

    var startDate by remember { mutableStateOf(today()) }
    var endDate by remember { mutableStateOf(today()) }
    var datePickerTarget by remember { mutableStateOf<String?>(null) }

    val dateFilteredExpenses = if (viewMode == "year") {
        store.expenses.filter { monthOf(it.date).startsWith("$selectedYear-") }
    } else {
        val from = minOf(startDate, endDate)
        val to = maxOf(startDate, endDate)
        store.expenses.filter { it.date.take(10) in from..to }
    }
    val expenses = dateFilteredExpenses.filter {
        selectedCategoryId == "all" || it.categoryId == selectedCategoryId
    }

    val income = if (viewMode == "year") {
        store.incomes.filter { monthOf(it.date).startsWith("$selectedYear-") }.sumOf { it.amount }
    } else {
        store.incomes.filter { it.date in startDate..endDate }.sumOf { it.amount }
    }

    val total = expenses.sumOf { it.amount }
    val biggestExpense = expenses.maxByOrNull { it.amount }
    val averagePerTransaction = if (expenses.isNotEmpty()) total / expenses.size else 0.0
    val periodMonths = if (viewMode == "year") {
        12
    } else {
        val from = minOf(startDate, endDate)
        val to = maxOf(startDate, endDate)
        val fromYear = from.take(4).toIntOrNull() ?: 0
        val fromMonth = from.substring(5, 7).toIntOrNull() ?: 1
        val toYear = to.take(4).toIntOrNull() ?: fromYear
        val toMonth = to.substring(5, 7).toIntOrNull() ?: fromMonth
        ((toYear - fromYear) * 12 + (toMonth - fromMonth) + 1).coerceAtLeast(1)
    }
    val averagePerMonth = total / periodMonths.toDouble()
    val periodDays = if (viewMode == "year") {
        Calendar.getInstance().apply {
            set(Calendar.YEAR, selectedYear)
        }.getActualMaximum(Calendar.DAY_OF_YEAR)
    } else {
        val from = minOf(startDate, endDate)
        val to = maxOf(startDate, endDate)
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val fromMillis = dateFormat.parse(from)?.time ?: 0L
        val toMillis = dateFormat.parse(to)?.time ?: fromMillis
        (((toMillis - fromMillis) / (24L * 60L * 60L * 1000L)) + 1L).coerceAtLeast(1L).toInt()
    }.coerceAtLeast(1)
    val averagePerDay = total / periodDays.toDouble()

    val grouped = store.categories.map { category ->
        category to expenses.filter { it.categoryId == category.id }.sumOf { it.amount }
    }.filter { it.second > 0 }.sortedByDescending { it.second }

    val monthExpenses = store.expenses.filter {
        monthOf(it.date) == month &&
                (selectedCategoryId == "all" || it.categoryId == selectedCategoryId)
    }
    val monthTotal = monthExpenses.sumOf { it.amount }
    val monthIncome = store.incomes.filter { monthOf(it.date) == month }.sumOf { it.amount }

    Column(Modifier.fillMaxSize().background(Color(0xFFF6F8F7))) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") }
            Column {
                Text(
                    "STATYSTYKI",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF173D2F)
                )
                Text(
                    if (viewMode == "year") "Podsumowanie roczne" else "Analiza wybranego okresu",
                    fontSize = 11.sp,
                    color = Color(0xFF6B7C73)
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .background(Color(0xFFE0E0E0), RoundedCornerShape(20.dp))
                    .padding(2.dp)
            ) {
                listOf("year" to Icons.Default.CalendarMonth, "period" to Icons.Default.BarChart).forEach { (m, icon) ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (viewMode == m) Color.White else Color.Transparent)
                            .clickable { viewMode = m }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            icon,
                            null,
                            Modifier.size(18.dp),
                            tint = if (viewMode == m) Color(0xFF278B68) else Color.Gray
                        )
                    }
                }
            }
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(Color.White),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        if (viewMode == "year") {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("ROK", fontWeight = FontWeight.Bold, color = Color(0xFF455A64))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton({ selectedYear-- }) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Poprzedni rok")
                                    }
                                    Text(
                                        "$selectedYear",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    IconButton({ selectedYear++ }) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, "Następny rok")
                                    }
                                }
                            }
                        } else {
                            Text("WYBRANY OKRES", fontWeight = FontWeight.Bold, color = Color(0xFF455A64))
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    startDate,
                                    {},
                                    readOnly = true,
                                    modifier = Modifier.weight(1f).clickable { datePickerTarget = "start" },
                                    label = { Text("Od") },
                                    enabled = false,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        disabledTextColor = Color.Black,
                                        disabledBorderColor = Color.LightGray,
                                        disabledLabelColor = Color.Gray
                                    )
                                )
                                OutlinedTextField(
                                    endDate,
                                    {},
                                    readOnly = true,
                                    modifier = Modifier.weight(1f).clickable { datePickerTarget = "end" },
                                    label = { Text("Do") },
                                    enabled = false,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        disabledTextColor = Color.Black,
                                        disabledBorderColor = Color.LightGray,
                                        disabledLabelColor = Color.Gray
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Text("KATEGORIA", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
                        Spacer(Modifier.height(6.dp))
                        Box {
                            val selectedCategory = store.categories.firstOrNull { it.id == selectedCategoryId }
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable { categoryMenuExpanded = true },
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFF1F7F4),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD5E8DD))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (selectedCategoryId == "all") "📊  Wszystkie kategorie" else "${selectedCategory?.emoji ?: "💰"}  ${selectedCategory?.name ?: "Kategoria"}",
                                        modifier = Modifier.weight(1f),
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF1F513E)
                                    )
                                    Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, Modifier.size(16.dp), tint = Color(0xFF278B68))
                                }
                            }
                            DropdownMenu(
                                expanded = categoryMenuExpanded,
                                onDismissRequest = { categoryMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("📊  Wszystkie kategorie") },
                                    onClick = { selectedCategoryId = "all"; categoryMenuExpanded = false }
                                )
                                store.categories.forEach { category ->
                                    DropdownMenuItem(
                                        text = { Text("${category.emoji}  ${category.name}") },
                                        onClick = { selectedCategoryId = category.id; categoryMenuExpanded = false }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(if (viewMode == "year") "SUMA ROKU" else "SUMA OKRESU", fontSize = 12.sp, color = Color.Gray)
                        Text(
                            money(total),
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFC62828)
                        )
                        Text(
                            "Dochód: ${money(income)}  •  Bilans: ${money(income - total)}",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "ANALIZA WYDATKÓW",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF455A64)
                        )
                        Spacer(Modifier.height(10.dp))
                        CategoryMetricRow("Łącznie wydano", money(total))
                        Spacer(Modifier.height(8.dp))
                        CategoryMetricRow("Średnio / dzień", money(averagePerDay))
                        Spacer(Modifier.height(8.dp))
                        CategoryMetricRow("Średni wydatek w miesiącu", money(averagePerMonth))
                        Spacer(Modifier.height(8.dp))
                        CategoryMetricRow(
                            "Największy wydatek",
                            biggestExpense?.let { money(it.amount) } ?: money(0.0),
                            biggestExpense?.let { it.description.ifBlank { "Wydatek" } }
                        )
                    }
                }
            }

            if (viewMode == "year") {
                item {
                    Text("MIESIĄCE • $selectedYear", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }

                items((1..12).toList()) { monthNumber ->
                    val ym = String.format(Locale.US, "%04d-%02d", selectedYear, monthNumber)
                    val mExpenses = store.expenses.filter {
                        monthOf(it.date) == ym &&
                                (selectedCategoryId == "all" || it.categoryId == selectedCategoryId)
                    }.sumOf { it.amount }
                    val mIncome = store.incomes.filter { monthOf(it.date) == ym }.sumOf { it.amount }
                    val active = ym == month

                    Card(
                        Modifier.fillMaxWidth().clickable { setMonth(ym) },
                        colors = CardDefaults.cardColors(if (active) Color(0xFFE8F4EE) else Color.White),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                monthLabel(ym).replace("$selectedYear", "").trim(),
                                Modifier.weight(1f),
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                            Column(horizontalAlignment = Alignment.End) {
                                Text(money(mExpenses), fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
                                if (mIncome > 0) Text(
                                    "dochód ${money(mIncome)}",
                                    fontSize = 11.sp,
                                    color = Color(0xFF087443)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    if (viewMode == "year") "SZCZEGÓŁY • ${monthLabel(month)}" else "SZCZEGÓŁY OKRESU",
                    fontWeight = FontWeight.Bold, fontSize = 16.sp
                )
            }

            if (viewMode == "year") {
                item {
                    SummaryCard(
                        Modifier.fillMaxWidth(),
                        "WYDATKI",
                        monthTotal,
                        Color(0xFFFCE7E5),
                        Color(0xFFC62828)
                    )
                }
                item {
                    SummaryCard(
                        Modifier.fillMaxWidth(),
                        "POZOSTAŁO",
                        monthIncome - monthTotal,
                        Color(0xFFE5F1F8),
                        Color(0xFF156082)
                    )
                }
                item {
                    SummaryCard(
                        Modifier.fillMaxWidth(),
                        "DOCHÓD",
                        monthIncome,
                        Color(0xFFE2F4E9),
                        Color(0xFF087443)
                    )
                }
            } else {
                item {
                    SummaryCard(
                        Modifier.fillMaxWidth(),
                        "POZOSTAŁO",
                        income - total,
                        Color(0xFFE5F1F8),
                        Color(0xFF156082)
                    )
                }
            }

            item {
                Text("PODZIAŁ WYDATKÓW", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }

            val displayGrouped = if (viewMode == "year") {
                store.categories.map { category ->
                    category to monthExpenses.filter { it.categoryId == category.id }.sumOf { it.amount }
                }.filter { it.second > 0 }.sortedByDescending { it.second }
            } else {
                grouped
            }

            val displayTotal = if (viewMode == "year") monthTotal else total

            if (displayGrouped.isNotEmpty()) {
                item {
                    ExpensePieChart(
                        grouped = displayGrouped,
                        total = displayTotal
                    )
                }
                items(displayGrouped) { (c, v) ->
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(Color.White)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row {
                                Text(
                                    "${c.emoji} ${c.name}",
                                    Modifier.weight(1f)
                                )
                                Text(money(v), fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(5.dp))
                            val share = if (displayTotal > 0) (v / displayTotal).toFloat().coerceIn(0f, 1f) else 0f
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LinearProgressIndicator(
                                    progress = { share },
                                    modifier = Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(8.dp)),
                                    color = Color(0xFF278B68),
                                    trackColor = Color(0xFFE6EEE9)
                                )
                                Text(
                                    "${(share * 100).toInt()}%",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF278B68)
                                )
                            }
                        }
                    }
                }
            } else {
                item { Empty("Brak wydatków.") }
            }
        }
    }

    if (datePickerTarget != null) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        )
        DatePickerDialog(
            onDismissRequest = { datePickerTarget = null },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let {
                        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it))
                        if (datePickerTarget == "start") startDate = d else endDate = d
                    }
                    datePickerTarget = null
                }) { Text("OK") }
            }
        ) {
            DatePicker(state)
        }
    }
}

@Composable
fun SearchScreen(store: AppStore, back: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val list = store.expenses.filter {
        q.isNotBlank() && (it.description.contains(
            q,
            true
        ) || it.note.contains(
            q,
            true
        ) || store.categories.firstOrNull { c -> c.id == it.categoryId }?.name?.contains(
            q,
            true
        ) == true)
    }.sortedByDescending { it.createdAt.ifBlank { it.date } }
    Column(Modifier.fillMaxSize().background(Color(0xFFF6F8F7))) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") }
            Text(
                "WYSZUKIWANIE",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    q,
                    { q = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Szukaj w opisach, notatkach i kategoriach") },
                    singleLine = true
                )
            }
            if (q.isNotBlank()) item {
                Text(
                    "Znaleziono: ${list.size}",
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(list) { e -> ExpenseCard(e, {}, {}) }
            if (q.isNotBlank() && list.isEmpty()) item { Empty("Brak wyników.") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomeScreen(store: AppStore, month: String, back: () -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Income?>(null) }
    val list = store.incomes.filter { monthOf(it.date) == month }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DOCHODY • ${monthLabel(month)}") },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") } })
        },
        floatingActionButton = {
            FloatingActionButton(
                { editing = null; dialog = true },
                containerColor = Color(0xFF278B68)
            ) { Icon(Icons.Default.Add, "Dodaj", tint = Color.White) }
        }) { p ->
        LazyColumn(
            Modifier.fillMaxSize().padding(p).padding(16.dp),
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SummaryCard(
                    Modifier.fillMaxWidth(),
                    "SUMA DOCHODÓW",
                    list.sumOf { it.amount },
                    Color(0xFFE2F4E9),
                    Color(0xFF087443)
                )
            }
            itemsIndexed(list, key = { _, i -> i.id }) { index, i ->
                PortfolioReveal(index) {
                    IncomeCard(i,
                        { editing = i; dialog = true },
                        { store.deleteIncome(i.id) })
                }
            }; if (list.isEmpty()) item { Empty("Brak dochodów.") }
        }
    }
    if (dialog) IncomeDialog(editing, month,
        { dialog = false }) {
        if (editing == null) store.addIncome(it) else store.updateIncome(
            it
        ); dialog = false
    }
}

@Composable
fun IncomeCard(i: Income, edit: () -> Unit, delete: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(Color.White),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    i.source,
                    fontWeight = FontWeight.SemiBold
                ); Text(i.date, fontSize = 12.sp, color = Color.Gray)
            }; Text(
            money(i.amount),
            fontWeight = FontWeight.Bold
        ); IconButton(edit) {
            Icon(
                Icons.Default.Edit,
                "Edytuj"
            )
        }; IconButton(delete) { Icon(Icons.Default.Delete, "Usuń", tint = Color.Red) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomeDialog(initial: Income?, month: String, dismiss: () -> Unit, save: (Income) -> Unit) {
    var source by remember { mutableStateOf(initial?.source ?: "") }
    var amount by remember {
        mutableStateOf(
            initial?.amount?.toString()?.replace('.', ',') ?: ""
        )
    }
    var date by remember {
        mutableStateOf(initial?.date ?: today())
    }
    var error by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (initial == null) "Dodaj dochód" else "Edytuj dochód") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    amount,
                    { amount = it },
                    label = { Text("Kwota") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    source,
                    { source = it },
                    label = { Text("Opis") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    date,
                    { date = it },
                    label = { Text("Data") },
                    singleLine = true,
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth().clickable { showDatePicker = true },
                    trailingIcon = {
                        IconButton({ showDatePicker = true }) {
                            Icon(Icons.Default.CalendarMonth, null)
                        }
                    },
                    enabled = false,
                    colors = OutlinedTextFieldDefaults.colors(
                        disabledTextColor = Color.Black,
                        disabledBorderColor = Color.LightGray,
                        disabledLabelColor = Color.Gray,
                        disabledTrailingIconColor = Color(0xFF278B68)
                    )
                )
                if (error.isNotBlank()) Text(error, color = Color.Red, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton({
                val n = amount.replace(',', '.').toDoubleOrNull()
                if (source.isBlank()) error = "Podaj źródło."
                else if (n == null || n <= 0) error = "Podaj poprawną kwotę."
                else save(
                    Income(
                        initial?.id ?: UUID.randomUUID().toString(),
                        source.trim(),
                        n,
                        date.trim()
                    )
                )
            }) { Text("ZAPISZ") }
        },
        dismissButton = { TextButton(dismiss) { Text("ANULUJ") } })

    if (showDatePicker) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let {
                        date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it))
                    }
                    showDatePicker = false
                }) { Text("OK") }
            }
        ) {
            DatePicker(state)
        }
    }
}


@Composable
fun SettingsScreen(store: AppStore, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var categoryDialog by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Category?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var updateChecking by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf("") }

    val create =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) {
                try {
                    context.contentResolver.openOutputStream(uri)
                        ?.use { it.write(store.exportJson().toByteArray()) }
                    message = "Kopia została zapisana."
                } catch (_: Exception) {
                    message = "Nie udało się zapisać kopii."
                }
            }
        }
    val open =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    val json = context.contentResolver.openInputStream(uri)?.bufferedReader()
                        ?.use { it.readText() } ?: ""
                    message =
                        if (store.importJson(json)) "Kopia została przywrócona." else "Nieprawidłowy plik kopii."
                } catch (_: Exception) {
                    message = "Nie udało się odczytać kopii."
                }
            }
        }

    Column(Modifier.fillMaxSize().background(Color(0xFFF6F8F7))) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") }
            Text(
                "USTAWIENIA",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(Color.White)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            "☁️ Synchronizacja z chmurą",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(store.cloudStatus, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        if (FirebaseCloud.isLoggedIn()) {
                            Text(
                                "Konto jest zalogowane. Dane są synchronizowane z Firestore.",
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { FirebaseCloud.logout() }) { Text("WYLOGUJ") }
                        } else {
                            Text(
                                "Aby odzyskać dane po usunięciu aplikacji, zaloguj się do konta Firebase.",
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                email,
                                { email = it },
                                label = { Text("E-mail") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                password,
                                { password = it },
                                label = { Text("Hasło") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    FirebaseCloud.login(email, password) { ok, text ->
                                        message = text
                                    }
                                }) { Text("ZALOGUJ") }
                                Button(onClick = {
                                    FirebaseCloud.register(
                                        email,
                                        password
                                    ) { ok, text -> message = text }
                                }) { Text("UTWÓRZ KONTO") }
                            }
                        }
                    }
                }
            }

            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(Color.White)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Kopia zapasowa", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Dodatkowa kopia wszystkich danych w pliku JSON.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({
                                try {
                                    create.launch("Wydatki-backup.json")
                                } catch (e: Exception) {
                                    message = "Brak menedżera plików na urządzeniu."
                                }
                            }) { Text("EKSPORTUJ") }
                            Button({
                                try {
                                    open.launch(arrayOf("application/json", "text/*", "*/*"))
                                } catch (e: Exception) {
                                    message = "Brak menedżera plików na urządzeniu."
                                }
                            }) { Text("IMPORTUJ") }
                        }
                        if (message.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(message, fontSize = 12.sp)
                        }
                    }
                }
            }

            item { Text("Kategorie", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            item {
                Button({ edit = null; categoryDialog = true }) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(5.dp))
                    Text("DODAJ KATEGORIĘ")
                }
            }
            items(store.categories) { c ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(Color.White)) {
                    Row(
                        Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(c.emoji, fontSize = 23.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(c.name, Modifier.weight(1f))
                        IconButton({
                            edit = c; categoryDialog = true
                        }) { Icon(Icons.Default.Edit, "Edytuj") }
                        IconButton({ store.deleteCategory(c.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                "Usuń",
                                tint = Color.Red
                            )
                        }
                    }
                }
            }

            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(Color.White)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            if (isBetaBuild()) "🧪 Kanał TEST" else "Aktualizacje",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isBetaBuild()) {
                                "Prywatne wersje testowe są pobierane z Firebase Storage."
                            } else {
                                "Sprawdzanie nowych wersji z GitHub Releases."
                            },
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(enabled = !updateChecking, onClick = {
                            updateChecking = true
                            updateMessage = "Sprawdzanie…"
                            if (isBetaBuild()) {
                                checkBetaLatestRelease(allowSameVersion = true) { betaRelease ->
                                    updateChecking = false
                                    if (betaRelease == null) {
                                        updateMessage = "Brak dostępnej wersji TEST lub brak dostępu."
                                    } else {
                                        scope.launch {
                                            val backupJson = store.exportJson()
                                            savePreUpdateJsonBackup(context, backupJson, betaRelease.versionName)
                                            saveAutomaticJsonBackup(context, backupJson)
                                            withContext(Dispatchers.IO) {
                                                FirebaseCloud.backupBeforeUpdate(store, backupJson)
                                            }
                                            updateMessage = "Pobieranie ${betaRelease.versionName} z Firebase…"
                                            installBetaRelease(context, betaRelease)
                                        }
                                    }
                                }
                            } else {
                                scope.launch {
                                    val release = GithubUpdater.check(context)
                                    updateChecking = false
                                    if (release == null) {
                                        updateMessage =
                                            "Brak nowszej wersji lub nie skonfigurowano GitHub."
                                    } else {
                                        val backupJson = store.exportJson()

                                        // Ręczne wykrycie nowej wersji też uruchamia backup.
                                        savePreUpdateJsonBackup(context, backupJson, release.tag)
                                        saveAutomaticJsonBackup(context, backupJson)

                                        scope.launch(Dispatchers.IO) {
                                            FirebaseCloud.backupBeforeUpdate(store, backupJson)
                                        }

                                        updateMessage =
                                            "Dostępna wersja ${release.tag}. Wykonano kopię zapasową."
                                    }
                                }
                            }
                        }) {
                            Icon(Icons.Default.AutoAwesome, null)
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (updateChecking) "SPRAWDZANIE…"
                                else if (isBetaBuild()) "SPRAWDŹ AKTUALIZACJĘ TEST"
                                else "SPRAWDŹ AKTUALIZACJĘ"
                            )
                        }
                        if (updateMessage.isNotBlank()) Text(updateMessage, fontSize = 12.sp)
                    }
                }
            }

            item {
                var pinDialog by remember { mutableStateOf(false) }
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(Color.White)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Bezpieczeństwo", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Zabezpiecz dostęp do aplikacji kodem PIN lub biometrią.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(12.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, null, tint = Color(0xFF278B68), modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Kod PIN", Modifier.weight(1f))
                            Switch(
                                checked = store.securityPin != null,
                                onCheckedChange = {
                                    if (it) pinDialog = true
                                    else {
                                        store.setPin(null)
                                        store.setBiometric(false)
                                    }
                                }
                            )
                        }

                        if (store.securityPin != null) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Fingerprint, null, tint = Color(0xFF278B68), modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Text("Logowanie biometryczne", Modifier.weight(1f))
                                Switch(
                                    checked = store.biometricEnabled,
                                    onCheckedChange = { store.setBiometric(it) }
                                )
                            }
                        }
                    }
                }
                if (pinDialog) {
                    PinDialog(
                        dismiss = { pinDialog = false },
                        onSet = { store.setPin(it); pinDialog = false }
                    )
                }
            }
        }
    }

    if (categoryDialog) {
        CategoryDialog(edit, { categoryDialog = false }) {
            if (edit == null) store.addCategory(it) else store.updateCategory(it)
            categoryDialog = false
        }
    }
}

@Composable
fun CategoryDialog(initial: Category?, dismiss: () -> Unit, save: (Category) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var emoji by remember { mutableStateOf(initial?.emoji ?: "💰") }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (initial == null) "Dodaj kategorię" else "Edytuj kategorię") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text("Nazwa") },
                    singleLine = true
                ); OutlinedTextField(
                emoji,
                { emoji = it },
                label = { Text("Emoji") },
                singleLine = true
            )
            }
        },
        confirmButton = {
            TextButton({
                if (name.isNotBlank()) save(
                    Category(
                        initial?.id ?: UUID.randomUUID().toString(),
                        name.trim(),
                        emoji.ifBlank { "💰" },
                        initial?.sort ?: 999
                    )
                )
            }) { Text("ZAPISZ") }
        },
        dismissButton = { TextButton(dismiss) { Text("ANULUJ") } })
}

@Composable
fun PinDialog(dismiss: () -> Unit, onSet: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var step by remember { mutableIntStateOf(1) } // 1: wpisz, 2: potwierdź
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(
                if (step == 1) "Ustaw kod PIN" else "Potwierdź kod PIN",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (step == 1) "Wprowadź 4 cyfry" else "Wprowadź PIN ponownie",
                    fontSize = 14.sp,
                    color = Color.Gray
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val current = if (step == 1) pin else confirm
                    repeat(4) { index ->
                        Box(
                            Modifier
                                .size(16.dp)
                                .background(
                                    if (index < current.length) Color(0xFF278B68) else Color(0xFFE0E0E0),
                                    CircleShape
                                )
                        )
                    }
                }
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, color = Color.Red, fontSize = 12.sp)
                }

                Spacer(Modifier.height(24.dp))
                val numbers = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "DEL")
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    numbers.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { num ->
                                if (num.isEmpty()) Spacer(Modifier.size(54.dp))
                                else Box(
                                    Modifier
                                        .size(54.dp)
                                        .background(Color(0xFFF5F7F6), CircleShape)
                                        .clickable {
                                            if (num == "DEL") {
                                                if (step == 1 && pin.isNotEmpty()) pin = pin.dropLast(1)
                                                if (step == 2 && confirm.isNotEmpty()) confirm =
                                                    confirm.dropLast(1)
                                            } else {
                                                if (step == 1 && pin.length < 4) {
                                                    pin += num
                                                    if (pin.length == 4) {
                                                        step = 2
                                                        error = ""
                                                    }
                                                } else if (step == 2 && confirm.length < 4) {
                                                    confirm += num
                                                    if (confirm.length == 4) {
                                                        if (confirm == pin) onSet(pin)
                                                        else {
                                                            confirm = ""
                                                            error = "Kody PIN nie są zgodne."
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (num == "DEL") Icon(
                                        Icons.Default.Backspace,
                                        null,
                                        Modifier.size(22.dp),
                                        tint = Color(0xFF546E7A)
                                    )
                                    else Text(
                                        num,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF263238)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(dismiss) { Text("ANULUJ") } }
    )
}

fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun BottomBar(tab: (String) -> Unit, selected: String) {
    Row(
        Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        BottomItem("🏠", "Pulpit", selected == "dashboard") { tab("dashboard") }
        BottomItem("💸", "Wydatki", selected == "expenses") { tab("expenses") }
        BottomItem("💰", "Dochody", selected == "income") { tab("income") }
        BottomItem("⚙️", "Ustawienia", selected == "settings") { tab("settings") }
    }
}

@Composable
fun BottomItem(e: String, t: String, s: Boolean, on: () -> Unit) {
    val iconSize = if (s) 24.dp else 20.dp
    val textColor = if (s) Color(0xFF278B68) else Color.Gray
    Column(
        Modifier.clickable(onClick = on).padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(e, fontSize = iconSize.value.sp)
        Text(
            t,
            fontSize = 11.sp,
            color = textColor,
            fontWeight = if (s) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
fun ExpensePieChart(grouped: List<Pair<Category, Double>>, total: Double) {
    val colors = listOf(
        Color(0xFF278B68), Color(0xFFC62828), Color(0xFF156082), Color(0xFFF9A825),
        Color(0xFF6A1B9A), Color(0xFFAD1457), Color(0xFF2E7D32), Color(0xFFEF6C00)
    )

    Box(
        Modifier
            .fillMaxWidth()
            .height(200.dp)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(150.dp)) {
            var startAngle = -90f
            grouped.forEachIndexed { index, pair ->
                val sweepAngle = (pair.second / total * 360f).toFloat()
                drawArc(
                    color = colors[index % colors.size],
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    style = Stroke(width = 30.dp.toPx())
                )
                startAngle += sweepAngle
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Wydatki", fontSize = 12.sp, color = Color.Gray)
            Text(money(total), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
fun Empty(text: String) {
    Box(
        Modifier.fillMaxWidth().padding(30.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color.Gray) }
}


fun showUpdateNotification(context: Context, tagName: String) {
    try {
        val prefs = context.getSharedPreferences("wydatki_update_prefs", Context.MODE_PRIVATE)
        val lastNotified = prefs.getString("last_notified_version", "")
        if (lastNotified == tagName) return
        prefs.edit().putString("last_notified_version", tagName).commit()

        val channelId = "app_updates_channel"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Aktualizacje aplikacji",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Powiadomienia o dostępnych nowych wersjach aplikacji"
            }
            notificationManager.createNotificationChannel(channel)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return
            }
        }

        // Kliknięcie powiadomienia wraca do aplikacji.
        // Aktualizacja jest pobierana i instalowana z poziomu aplikacji.
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?: Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Wydatki – dostępna aktualizacja")
            .setContentText("Wydatki $tagName jest już dostępna.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(1001, notification)
    } catch (_: Exception) {}
}


private const val UPDATE_PREFS = "wydatki_update_prefs"
private const val PREF_PENDING_UPDATE_TAG = "pending_update_tag"
private const val PREF_PENDING_UPDATE_BEFORE_TIME = "pending_update_before_time"

private fun installedUpdateTime(context: Context): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.GINGERBREAD) return 0L
    return try {
        context.packageManager
            .getPackageInfo(context.packageName, 0)
            .lastUpdateTime
    } catch (_: Exception) {
        0L
    }
}

private fun rememberUpdateInstallStarted(context: Context, tag: String) {
    context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_PENDING_UPDATE_TAG, tag)
        .putLong(PREF_PENDING_UPDATE_BEFORE_TIME, installedUpdateTime(context))
        .commit()
}

private fun updateWasInstalled(context: Context, tag: String): Boolean {
    val prefs = context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
    val pendingTag = prefs.getString(PREF_PENDING_UPDATE_TAG, null)
    if (pendingTag != tag) return false

    val beforeTime = prefs.getLong(PREF_PENDING_UPDATE_BEFORE_TIME, 0L)
    val currentTime = installedUpdateTime(context)

    if (beforeTime > 0L && currentTime > beforeTime) {
        prefs.edit()
            .remove(PREF_PENDING_UPDATE_TAG)
            .remove(PREF_PENDING_UPDATE_BEFORE_TIME)
            .commit()
        return true
    }

    return false
}

object GithubUpdater {
    // Pobieranie ustawień z build.gradle (BuildConfig)
    private const val GITHUB_OWNER = BuildConfig.GITHUB_OWNER
    private const val GITHUB_REPO = BuildConfig.GITHUB_REPO
    private val CURRENT_VERSION: String
        get() = BuildConfig.VERSION_NAME

    suspend fun check(context: Context): ReleaseInfo? = withContext(Dispatchers.IO) {
        try {
            val c =
                URL("https://api.github.com/repos/${GITHUB_OWNER}/${GITHUB_REPO}/releases/latest").openConnection() as HttpURLConnection
            c.connectTimeout = 7000
            c.readTimeout = 7000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = o.getString("tag_name").removePrefix("v")

            // Po instalacji tego konkretnego APK nie pokazuj ponownie tej samej aktualizacji.
            // Używamy lastUpdateTime, więc działa to nawet wtedy, gdy versionName w Gradle
            // przypadkowo pozostał bez zmian.
            if (updateWasInstalled(context, tag)) return@withContext null

            if (!isNewer(tag, CURRENT_VERSION)) return@withContext null
            val assets = o.optJSONArray("assets") ?: return@withContext null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk", true)) return@withContext ReleaseInfo(
                    tag,
                    a.getString("browser_download_url")
                )
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun isNewer(a: String, b: String): Boolean {
        fun parts(v: String) = v.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            .let { it + List(max(0, 3 - it.size)) { 0 } }

        val x = parts(a)
        val y = parts(b)
        for (i in 0..2) if (x[i] != y[i]) return x[i] > y[i]
        return false
    }

    suspend fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val file = File(dir, "Wydatki-${release.tag}.apk")

            val connection =
                URL(release.apkUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.connect()

            val total = connection.contentLength.toLong()
            var downloaded = 0L

            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)

                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break

                        output.write(buffer, 0, count)
                        downloaded += count

                        if (total > 0) {
                            val progress =
                                ((downloaded * 100L) / total)
                                    .toInt()
                                    .coerceIn(0, 100)

                            withContext(Dispatchers.Main) {
                                onProgress(progress)
                            }
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                onProgress(100)
            }

            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            // Android 8+ wymaga zgody na instalowanie APK spoza sklepu.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                withContext(Dispatchers.Main) {
                    context.startActivity(
                        Intent(
                            AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                return@withContext false
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            // Zapamiętaj konkretną wersję dopiero tuż przed uruchomieniem instalatora.
            // Przy anulowaniu instalacji znacznik nie zostanie uznany za zainstalowany,
            // więc przy następnym uruchomieniu aktualizacja pojawi się ponownie.
            rememberUpdateInstallStarted(context, release.tag)

            withContext(Dispatchers.Main) {
                context.startActivity(intent)
            }

            true
        } catch (_: Exception) {
            false
        }
    }
}
