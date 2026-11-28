package cz.kalendar.ui

import cz.kalendar.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Nabídka barev: barvy událostí Google Kalendáře + doplňkové odstíny. */
val COLOR_PALETTE: List<Pair<Int, Int>> = listOf(
    0xFFD50000.toInt() to R.string.color_tomato,
    0xFFE67C73.toInt() to R.string.color_flamingo,
    0xFFF4511E.toInt() to R.string.color_tangerine,
    0xFFF6BF26.toInt() to R.string.color_banana,
    0xFF33B679.toInt() to R.string.color_sage,
    0xFF0B8043.toInt() to R.string.color_basil,
    0xFF039BE5.toInt() to R.string.color_peacock,
    0xFF3F51B5.toInt() to R.string.color_blueberry,
    0xFF7986CB.toInt() to R.string.color_lavender,
    0xFF8E24AA.toInt() to R.string.color_grape,
    0xFF616161.toInt() to R.string.color_graphite,
    0xFFAD1457.toInt() to R.string.color_raspberry,
    0xFFEF6C00.toInt() to R.string.color_pumpkin,
    0xFFC0CA33.toInt() to R.string.color_avocado,
    0xFF7CB342.toInt() to R.string.color_pistachio,
    0xFF009688.toInt() to R.string.color_eucalyptus,
    0xFF4285F4.toInt() to R.string.color_cobalt,
    0xFFB39DDB.toInt() to R.string.color_heather,
    0xFF795548.toInt() to R.string.color_cocoa,
    0xFFA79B8E.toInt() to R.string.color_slate,
    0xFFE4C441.toInt() to R.string.color_citron,
)

private const val PALETTE_COLUMNS = 6

/** Volba rozsahu v dialogu barvy (např. jen tento výskyt / celá série). */
data class ColorScopeOption<T>(val value: T, val label: String)

/**
 * Dialog pro výběr barvy. [current] je právě nastavená vlastní barva (null = výchozí),
 * [defaultColor] barva, která platí bez vlastní barvy. Výběr barvy dialog rovnou potvrdí.
 */
@Composable
fun <T> ColorPickerDialog(
    title: String,
    scopes: List<ColorScopeOption<T>>,
    selectedScope: T,
    onScopeChange: (T) -> Unit,
    current: Int?,
    defaultColor: Int,
    defaultLabel: String,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (scopes.size > 1) {
                    scopes.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = option.value == selectedScope,
                                    onClick = { onScopeChange(option.value) },
                                    role = Role.RadioButton,
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option.value == selectedScope, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(option.label)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                COLOR_PALETTE.chunked(PALETTE_COLUMNS).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        row.forEach { (color, name) ->
                            Swatch(color = color, name = L10n.str(name), selected = current == color) { onPick(color) }
                        }
                        repeat(PALETTE_COLUMNS - row.size) { Spacer(Modifier.size(SWATCH_SIZE)) }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onPick(null) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Swatch(color = defaultColor, name = defaultLabel, selected = current == null, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(defaultLabel, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(L10n.str(R.string.close)) } },
    )
}

private val SWATCH_SIZE = 36.dp

@Composable
private fun Swatch(color: Int, name: String, selected: Boolean, onClick: (() -> Unit)?) {
    val c = color.toComposeColor()
    Box(
        modifier = Modifier
            .size(SWATCH_SIZE)
            .clip(CircleShape)
            .background(c)
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier,
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = c.onColor())
    }
}
