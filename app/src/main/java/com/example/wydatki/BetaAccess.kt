package com.example.wydatki

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FirebaseStorage
import org.json.JSONObject
import java.io.File

internal data class BetaRelease(
    val versionCode: Int,
    val versionName: String
)

internal fun isBetaBuild(): Boolean =
    BuildConfig.VERSION_NAME.startsWith("TEST-")

private const val BETA_APK_PATH = "beta/releases/latest.apk"
private const val BETA_RELEASE_INFO_PATH = "beta/releases/latest.json"

@Composable
internal fun BetaAccessGate(content: @Composable () -> Unit) {
    val auth = remember { runCatching { FirebaseAuth.getInstance() }.getOrNull() }
    val db = remember { runCatching { FirebaseFirestore.getInstance() }.getOrNull() }

    var uid by remember(auth) { mutableStateOf(auth?.currentUser?.uid) }
    var access by remember { mutableStateOf<Boolean?>(null) }
    var accessError by remember { mutableStateOf<String?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var checkNonce by remember { mutableIntStateOf(0) }

    DisposableEffect(auth) {
        if (auth == null) {
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { state ->
                uid = state.currentUser?.uid
                access = null
                accessError = null
                message = ""
            }
            auth.addAuthStateListener(listener)
            onDispose { auth.removeAuthStateListener(listener) }
        }
    }

    DisposableEffect(db, uid, checkNonce) {
        if (db == null || uid.isNullOrBlank()) {
            access = null
            accessError = null
            onDispose { }
        } else {
            access = null
            accessError = null
            val registration = db.collection("betaTesters")
                .document(uid!!)
                .addSnapshotListener(MetadataChanges.INCLUDE) { document, error ->
                    when {
                        error != null -> {
                            access = false
                            accessError = error.localizedMessage
                                ?: "Nie udało się sprawdzić uprawnień testera."
                        }
                        document != null && !document.metadata.isFromCache -> {
                            access = document.getBoolean("active") == true
                            accessError = null
                        }
                    }
                }
            onDispose { registration.remove() }
        }
    }

    if (access == true) {
        content()
        return
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("🧪", style = MaterialTheme.typography.displayLarge)
            Spacer(Modifier.height(12.dp))
            Text(
                "Wydatki – kanał TEST",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Ta wersja jest przeznaczona wyłącznie dla zaproszonych testerów. Zaloguj się kontem dodanym do listy betaTesters w Firebase.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))

            when {
                auth == null || db == null -> {
                    Text(
                        "Nie można uruchomić Firebase. Sprawdź konfigurację aplikacji.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                uid == null -> {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("E-mail") }
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Hasło") }
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                        onClick = {
                            busy = true
                            message = ""
                            FirebaseCloud.login(email, password) { _, result ->
                                busy = false
                                message = result
                            }
                        }
                    ) {
                        Text(if (busy) "LOGOWANIE…" else "ZALOGUJ")
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && email.isNotBlank() && password.length >= 6,
                        onClick = {
                            busy = true
                            message = ""
                            FirebaseCloud.register(email, password) { _, result ->
                                busy = false
                                message = result
                            }
                        }
                    ) {
                        Text("UTWÓRZ KONTO TESTERA")
                    }
                    Text(
                        "Po utworzeniu konta administrator musi nadać mu dostęp w Firebase.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (message.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(message, color = MaterialTheme.colorScheme.error)
                    }
                }
                access == null -> {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text("Sprawdzanie dostępu do kanału TEST…")
                    OutlinedButton(onClick = { auth.signOut() }) {
                        Text("WYLOGUJ")
                    }
                }
                else -> {
                    Text(
                        "To konto nie ma dostępu do wersji TEST.",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        accessError
                            ?: "Poproś administratora o dodanie Twojego UID do kolekcji betaTesters i ustawienie active = true."
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { checkNonce++ }) {
                        Text("SPRAWDŹ PONOWNIE")
                    }
                    OutlinedButton(onClick = { auth.signOut() }) {
                        Text("WYLOGUJ")
                    }
                }
            }
        }
    }
}

internal fun checkBetaLatestRelease(
    allowSameVersion: Boolean = false,
    onResult: (BetaRelease?) -> Unit
) {
    val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull()
    if (!isBetaBuild() || auth?.currentUser == null) {
        onResult(null)
        return
    }

    val releaseInfo = try {
        FirebaseStorage.getInstance().reference.child(BETA_RELEASE_INFO_PATH)
    } catch (error: Exception) {
        Log.e("BETA_UPDATE", "Firebase Storage nie jest skonfigurowany.", error)
        onResult(null)
        return
    }

    releaseInfo.getBytes(16L * 1024L)
        .addOnSuccessListener { bytes ->
            try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                val versionCode = json.optInt("versionCode", 0)
                val versionName = json.optString("versionName", "")
                val validTestVersion = versionName.startsWith("TEST-") &&
                    versionName.removePrefix("TEST-").toIntOrNull() != null

                val release = if (
                    validTestVersion &&
                    versionCode > 0 &&
                    (allowSameVersion || versionCode > BuildConfig.VERSION_CODE)
                ) {
                    BetaRelease(versionCode, versionName)
                } else {
                    null
                }
                onResult(release)
            } catch (e: Exception) {
                Log.e("BETA_UPDATE", "Nie udało się odczytać metadanych aktualizacji TEST.", e)
                onResult(null)
            }
        }
        .addOnFailureListener { error ->
            Log.i("BETA_UPDATE", "Brak aktualizacji TEST lub brak dostępu: ${error.message}")
            onResult(null)
        }
}

internal fun installBetaRelease(context: Context, release: BetaRelease) {
    val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull()
    val user = auth?.currentUser
    if (user == null) {
        Toast.makeText(context, "Zaloguj się na konto testera.", Toast.LENGTH_LONG).show()
        return
    }

    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(settingsIntent)
        Toast.makeText(
            context,
            "Zezwól aplikacji Wydatki na instalowanie nieznanych aplikacji, a następnie ponów pobieranie.",
            Toast.LENGTH_LONG
        ).show()
        return
    }

    val firestore = try {
        FirebaseFirestore.getInstance()
    } catch (error: Exception) {
        Log.e("BETA_UPDATE", "Firebase Firestore nie jest skonfigurowany.", error)
        Toast.makeText(context, "Firebase nie jest skonfigurowany.", Toast.LENGTH_LONG).show()
        return
    }

    firestore.collection("betaTesters")
        .document(user.uid)
        .get(Source.SERVER)
        .addOnSuccessListener { tester ->
            if (tester.getBoolean("active") != true) {
                Toast.makeText(
                    context,
                    "To konto nie ma już dostępu do testów.",
                    Toast.LENGTH_LONG
                ).show()
                return@addOnSuccessListener
            }

            Toast.makeText(
                context,
                "Pobieranie prywatnej wersji TEST ${release.versionName}…",
                Toast.LENGTH_LONG
            ).show()

            val apkFile = File(context.cacheDir, "updates/Wydatki-TEST-update.apk")
            apkFile.parentFile?.mkdirs()

            val apkReference = try {
                FirebaseStorage.getInstance().reference.child(BETA_APK_PATH)
            } catch (error: Exception) {
                Log.e("BETA_UPDATE", "Firebase Storage nie jest skonfigurowany.", error)
                Toast.makeText(
                    context,
                    "Firebase Storage nie jest skonfigurowany.",
                    Toast.LENGTH_LONG
                ).show()
                return@addOnSuccessListener
            }

            apkReference.getFile(apkFile)
                .addOnSuccessListener {
                    try {
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            apkFile
                        )
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        context.startActivity(installIntent)
                    } catch (error: Exception) {
                        Log.e("BETA_UPDATE", "Nie udało się uruchomić instalatora.", error)
                        Toast.makeText(
                            context,
                            "Nie udało się otworzyć instalatora APK.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                .addOnFailureListener { error ->
                    Log.e("BETA_UPDATE", "Pobieranie prywatnego APK nie powiodło się.", error)
                    Toast.makeText(
                        context,
                        "Brak dostępu do pliku TEST lub błąd pobierania.",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
        .addOnFailureListener { error ->
            Log.e("BETA_UPDATE", "Nie udało się ponownie zweryfikować testera.", error)
            Toast.makeText(
                context,
                "Nie można potwierdzić uprawnień testera.",
                Toast.LENGTH_LONG
            ).show()
        }
}
