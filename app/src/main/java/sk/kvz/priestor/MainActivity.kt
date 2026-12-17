package sk.kvz.priestor

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import sk.kvz.priestor.reminders.Reminders
import sk.kvz.priestor.ui.PriestorRoot
import sk.kvz.priestor.ui.theme.PriestorTheme

private val INVITE_HOSTS = setOf("priestor.jurajzachar.sk", "priestor.kvz.sk")
private val JOIN_CODE = Regex("[A-Za-z0-9]{4,12}")
private val SPACE_ID = Regex("[A-Za-z0-9]{1,64}")

class MainActivity : ComponentActivity() {

    /** Kód pozvánky z odkazu https://priestor.jurajzachar.sk/join/KOD (alebo staršieho priestor.kvz.sk) */
    private val pendingJoinCode = mutableStateOf<String?>(null)
    /** Oblasť, ktorú treba otvoriť (z notifikácie). */
    private val pendingSpaceId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        // Aktivita je verejná (odkazy s pozvánkou). Navigation by inak spracovala aj cudzí intent
        // a otvorila ľubovoľnú obrazovku – preto jej pôvodný intent nenecháme.
        setIntent(Intent(this, MainActivity::class.java))
        setContent {
            PriestorTheme {
                PriestorRoot(
                    joinCode = pendingJoinCode.value,
                    onJoinCodeHandled = { pendingJoinCode.value = null },
                    openSpaceId = pendingSpaceId.value,
                    onOpenSpaceHandled = { pendingSpaceId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        Reminders.syncNow(this)
    }

    /** Pri odchode z aplikácie: pripomienky a widgety podľa posledných zmien. */
    override fun onStop() {
        super.onStop()
        Reminders.syncNow(this)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.data?.let { uri ->
            if (uri.host in INVITE_HOSTS && uri.pathSegments.firstOrNull() == "join") {
                val code = uri.pathSegments.getOrNull(1) ?: uri.getQueryParameter("code")
                if (code != null && JOIN_CODE.matches(code)) pendingJoinCode.value = code.uppercase()
            }
        }
        // Extra môže poslať aj iná aplikácia v telefóne – pustíme iba platné ID dokumentu.
        intent.getStringExtra(Reminders.EXTRA_SPACE_ID)?.takeIf { SPACE_ID.matches(it) }?.let { pendingSpaceId.value = it }
    }
}
