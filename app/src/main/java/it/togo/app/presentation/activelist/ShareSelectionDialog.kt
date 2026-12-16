package it.togo.app.presentation.activelist

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import it.togo.app.presentation.components.dialogAccessibilityModifier
import it.togo.app.ui.theme.togoColors
import it.togo.app.ui.theme.togoTypography

internal enum class ShareSelection {
    SHOPPING,
    ACTIONS,
    BOTH,
}

internal fun buildShareIntent(
    selection: ShareSelection,
    shoppingText: String,
    actionsText: String,
): Intent {
    val subject = when (selection) {
        ShareSelection.SHOPPING -> "Lista spesa TOGO"
        ShareSelection.ACTIONS -> "Cose da fare TOGO"
        ShareSelection.BOTH -> "Lista spesa e cose da fare TOGO"
    }
    val sharedText = when (selection) {
        ShareSelection.SHOPPING -> shoppingText
        ShareSelection.ACTIONS -> actionsText
        ShareSelection.BOTH -> listOf(shoppingText, actionsText)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    }
    return Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, sharedText)
        .putExtra(Intent.EXTRA_SUBJECT, subject)
}

@Composable
internal fun ShareSelectionDialog(
    page: ActiveListPage,
    shoppingCount: Int,
    actionsCount: Int,
    onDismiss: () -> Unit,
    onShare: (ShareSelection) -> Unit,
) {
    var selected by rememberSaveable(page) {
        mutableStateOf(
            if (page == ActiveListPage.SHOPPING) ShareSelection.SHOPPING else ShareSelection.ACTIONS,
        )
    }
    val shoppingEnabled = shoppingCount > 0
    val actionsEnabled = actionsCount > 0
    val bothEnabled = shoppingEnabled && actionsEnabled
    // Il default resta la pagina corrente, anche se vuota. La conferma richiede
    // una scelta disponibile, ricalcolata a ogni aggiornamento dei conteggi.
    val selectedEnabled = when (selected) {
        ShareSelection.SHOPPING -> shoppingEnabled
        ShareSelection.ACTIONS -> actionsEnabled
        ShareSelection.BOTH -> bothEnabled
    }

    AlertDialog(
        modifier = dialogAccessibilityModifier("Cosa vuoi condividere?"),
        onDismissRequest = onDismiss,
        title = { Text("Cosa vuoi condividere?") },
        text = {
            Column(Modifier.selectableGroup()) {
                ShareSelectionOption(
                    text = "Solo spesa ($shoppingCount)",
                    selected = selected == ShareSelection.SHOPPING,
                    enabled = shoppingEnabled,
                    onClick = { selected = ShareSelection.SHOPPING },
                )
                ShareSelectionOption(
                    text = "Solo azioni ($actionsCount)",
                    selected = selected == ShareSelection.ACTIONS,
                    enabled = actionsEnabled,
                    onClick = { selected = ShareSelection.ACTIONS },
                )
                ShareSelectionOption(
                    text = "Entrambe (${shoppingCount + actionsCount})",
                    selected = selected == ShareSelection.BOTH,
                    enabled = bothEnabled,
                    onClick = { selected = ShareSelection.BOTH },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (selectedEnabled) onShare(selected) },
                enabled = selectedEnabled,
                modifier = Modifier.testTag("share_dialog_confirm"),
            ) {
                Text("Condividi")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        },
    )
}

@Composable
private fun ShareSelectionOption(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = togoColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = { if (enabled) onClick() },
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 8.dp)) {
            Text(text, color = if (enabled) colors.inkPrimary else colors.inkMuted)
            if (!enabled) {
                Text("Nessuna voce", style = togoTypography().caption, color = colors.inkMuted)
            }
        }
    }
}
