package io.github.armaxlab.doubleseal.app

import android.content.ClipData
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.armaxlab.doubleseal.wallet.Seal
import io.github.armaxlab.doubleseal.wallet.Xlm
import kotlinx.coroutines.launch

private const val EXPLORER = "https://stellar.expert/explorer/testnet"

@Composable
fun WalletApp(wallet: WalletViewModel) {
    val state = wallet.state
    val question = state.question.takeIf { it != Question.Unlock }
    // A new scroll position for each question, so that it always opens at the top.
    val scroll = key(question) { rememberScrollState() }
    LaunchedEffect(state.working != null) { scroll.animateScrollTo(0) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(scroll).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when {
                question is Question.Approve -> ApprovalScreen(question, wallet::answer)
                question is Question.WriteDown -> PhraseScreen(question, wallet::answer)
                state.address != null -> HomeScreen(state, state.address, wallet)
                else -> WelcomeScreen(state, wallet)
            }
        }
    }
}

@Composable
private fun WelcomeScreen(state: UiState, wallet: WalletViewModel) {
    // Kept here so that a typo does not cost all 24 words. Not saveable: they must
    // not end up in the saved state of the activity.
    var words by remember { mutableStateOf("") }
    Spacer(Modifier.height(32.dp))
    SealMark(Modifier.size(width = 112.dp, height = 72.dp))
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
    Text(stringResource(R.string.welcome_body), style = MaterialTheme.typography.bodyLarge)
    Muted(stringResource(R.string.welcome_limits))
    Progress(state.working)
    state.outcome?.let { OutcomeCard(it, onDismiss = null) }
    if (state.working != null) return
    if (wallet.hasKeys) {
        Button(onClick = wallet::open, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.retry)) }
        return
    }
    NoScreenLockPanel(wallet)
    Button(onClick = wallet::create, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.create_account)) }
    RestorePanel(words, onChange = { words = it }, onRestore = { wallet.restore(words) })
}

@Composable
private fun RestorePanel(words: String, onChange: (String) -> Unit, onRestore: () -> Unit) {
    Panel {
        Title(R.string.restore_title)
        OutlinedTextField(
            value = words,
            onValueChange = onChange,
            label = { Text(stringResource(R.string.restore_words)) },
            // The password type keeps keyboards from learning the words.
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = onRestore, enabled = words.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.restore))
        }
    }
    if (words.isNotEmpty()) HideFromScreenshots()
}

@Composable
private fun PhraseScreen(phrase: Question.WriteDown, onAnswer: (Boolean) -> Unit) {
    HideFromScreenshots()
    BackHandler { if (!phrase.isNew) onAnswer(true) }
    Text(
        stringResource(if (phrase.isNew) R.string.phrase_new_title else R.string.phrase_title),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Text(stringResource(R.string.phrase_body))
    Panel {
        val rows = (phrase.words.size + 1) / 2
        Row {
            for (column in phrase.words.withIndex().chunked(rows)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((index, word) in column) {
                        Text("${index + 1}".padStart(2) + "  $word", fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
    Button(onClick = { onAnswer(true) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (phrase.isNew) R.string.phrase_new_done else R.string.close))
    }
}

@Composable
private fun HomeScreen(state: UiState, address: String, wallet: WalletViewModel) {
    val idle = state.working == null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SealMark(Modifier.size(width = 44.dp, height = 28.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
    Progress(state.working)
    state.outcome?.let { OutcomeCard(it, wallet::dismissOutcome) }
    NoScreenLockPanel(wallet)

    Panel {
        Muted(stringResource(R.string.balance))
        Text(
            stringResource(R.string.amount_xlm, Xlm.format(state.balance)),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            SealLabel(Seal.ED25519, R.string.seal_ed25519_role)
            SealLabel(Seal.ML_DSA, R.string.seal_ml_dsa_role)
        }
        AddressField(R.string.account_address, address)
        Row {
            CopyButton(address)
            TextButton(onClick = wallet::addTestXlm, enabled = idle) { Text(stringResource(R.string.add_test_xlm)) }
        }
    }
    SendPanel(state.balance, idle, wallet::pay)
    Panel {
        Title(R.string.test_title)
        Muted(stringResource(R.string.test_body))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { wallet.payWithOnly(Seal.ED25519) }, enabled = idle) {
                Text(stringResource(R.string.test_ed25519))
            }
            OutlinedButton(onClick = { wallet.payWithOnly(Seal.ML_DSA) }, enabled = idle) {
                Text(stringResource(R.string.test_ml_dsa))
            }
        }
    }
    TextButton(onClick = wallet::showPhrase, enabled = idle) { Text(stringResource(R.string.phrase_show)) }
}

@Composable
private fun SendPanel(balance: Long, idle: Boolean, onReview: (String, Long) -> Unit) {
    var destination by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    val stroops = Xlm.parse(amount)
    val destinationError = R.string.destination_invalid.takeIf { destination.isNotEmpty() && !Xlm.isDestination(destination) }
    val amountError = when {
        amount.isEmpty() -> null
        stroops == null -> R.string.amount_invalid
        stroops > balance -> R.string.amount_too_large
        else -> null
    }
    Panel {
        Title(R.string.send)
        OutlinedTextField(
            value = destination,
            onValueChange = { destination = it.trim() },
            label = { Text(stringResource(R.string.destination)) },
            isError = destinationError != null,
            supportingText = destinationError?.let { { Text(stringResource(it)) } },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = amount,
            onValueChange = { amount = it.trim() },
            label = { Text(stringResource(R.string.amount)) },
            isError = amountError != null,
            supportingText = amountError?.let { { Text(stringResource(it)) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { if (stroops != null) onReview(destination, stroops) },
            enabled = idle && destination.isNotEmpty() && destinationError == null && stroops != null && amountError == null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.review_payment)) }
    }
}

@Composable
private fun ApprovalScreen(approval: Question.Approve, onAnswer: (Boolean) -> Unit) {
    BackHandler { onAnswer(false) }
    val payment = approval.payment
    Text(stringResource(R.string.approve_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(
        stringResource(R.string.amount_xlm, Xlm.format(payment.stroops)),
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Panel {
        AddressField(R.string.to, payment.to)
        AddressField(R.string.from, payment.from)
        Muted(stringResource(R.string.network))
        Text(stringResource(R.string.network_testnet))
        Muted(stringResource(R.string.signing_with))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (Seal.ED25519 in approval.seals) SealLabel(Seal.ED25519, R.string.seal_ed25519_role)
            if (Seal.ML_DSA in approval.seals) SealLabel(Seal.ML_DSA, R.string.seal_ml_dsa_role)
        }
    }
    Muted(stringResource(R.string.approve_source))
    Button(onClick = { onAnswer(true) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.approve)) }
    OutlinedButton(onClick = { onAnswer(false) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.reject)) }
}

@Composable
private fun OutcomeCard(outcome: Outcome, onDismiss: (() -> Unit)?) {
    val links = LocalUriHandler.current
    val (title, body) = when (outcome) {
        is Outcome.Paid -> R.string.paid_title to stringResource(R.string.paid_body, Xlm.format(outcome.fee))
        Outcome.Refused -> R.string.refused_title to stringResource(R.string.refused_body)
        is Outcome.Problem -> R.string.failed_title to stringResource(outcome.text)
        is Outcome.Failed -> R.string.failed_title to outcome.message
    }
    Panel {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleLarge,
            color = when (outcome) {
                is Outcome.Paid -> MaterialTheme.colorScheme.primary
                Outcome.Refused -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.error
            },
        )
        Text(body)
        Row {
            if (outcome is Outcome.Paid) {
                TextButton(onClick = { links.openUri("$EXPLORER/tx/${outcome.hash}") }) {
                    Text(stringResource(R.string.view_transaction))
                }
            }
            onDismiss?.let { TextButton(onClick = it) { Text(stringResource(R.string.close)) } }
        }
    }
}

@Composable
private fun NoScreenLockPanel(wallet: WalletViewModel) {
    var locked by remember { mutableStateOf(wallet.hasScreenLock) }
    LifecycleResumeEffect(wallet) {
        locked = wallet.hasScreenLock
        onPauseOrDispose {}
    }
    if (locked) return
    Panel {
        Text(
            stringResource(R.string.no_lock_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.error,
        )
        Text(stringResource(R.string.no_lock_body))
    }
}

/** Keeps the recovery words out of screenshots, recordings and the list of recent apps. */
@Composable
private fun HideFromScreenshots() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
private fun Progress(@StringRes working: Int?) {
    if (working == null) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(working))
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun CopyButton(text: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipData.newPlainText(null, text).toClipEntry()) } }) {
        Text(stringResource(R.string.copy))
    }
}

@Composable
private fun AddressField(@StringRes label: Int, address: String) {
    Column {
        Muted(stringResource(label))
        Text(address.chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SealLabel(seal: Seal, @StringRes role: Int) {
    val name = if (seal == Seal.ED25519) R.string.seal_ed25519 else R.string.seal_ml_dsa
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(14.dp)) { drawCircle(seal.color, style = Stroke(3.dp.toPx())) }
        Column {
            Text(stringResource(name), fontWeight = FontWeight.Medium)
            Text(stringResource(role), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Two linked rings, one per signature. */
@Composable
private fun SealMark(modifier: Modifier) {
    val rings: List<Pair<Color, Int>> = listOf(Seal.ED25519.color to -1, Seal.ML_DSA.color to 1)
    Canvas(modifier) {
        val stroke = size.height / 7
        val radius = (size.height - stroke) / 2
        for ((color, side) in rings) {
            val x = if (side < 0) radius + stroke / 2 else size.width - radius - stroke / 2
            drawCircle(color, radius, center.copy(x = x), style = Stroke(stroke))
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun Title(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
