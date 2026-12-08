package com.umbra.app.ui.tor

import com.umbra.app.ui.components.privateKeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.umbra.app.R
import com.umbra.app.ui.theme.MonoStyle
import java.util.Locale

/** The country's name in the user's language, for a lowercase ISO code as Tor uses them. */
internal fun countryName(code: String): String = runCatching {
    Locale.Builder().setRegion(code.uppercase(Locale.ROOT)).build().displayCountry
}.getOrNull()?.takeIf { it.isNotBlank() } ?: code.uppercase(Locale.ROOT)

/** Every country Tor's GeoIP can place a relay in, sorted by its local name. */
internal fun allCountries(): List<Pair<String, String>> =
    Locale.getISOCountries()
        .map { it.lowercase(Locale.ROOT) }
        .map { it to countryName(it) }
        .sortedBy { it.second }

/** Picks a set of countries: search box over a checkbox list, applied on Done. */
@Composable
internal fun CountryPickerDialog(
    title: String,
    selected: Set<String>,
    onDone: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val query = rememberTextFieldState()
    val chosen = remember { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            CountryPickerBody(
                query = query,
                chosen = chosen.value,
                onToggle = { code -> chosen.value = if (code in chosen.value) chosen.value - code else chosen.value + code }
            )
        },
        confirmButton = {
            TextButton(onClick = { onDone(chosen.value) }) { Text(stringResource(R.string.tor_country_done)) }
        },
        dismissButton = {
            TextButton(onClick = { chosen.value = emptySet() }) { Text(stringResource(R.string.tor_country_clear)) }
        }
    )
}

/** [CountryPickerDialog]'s body, stateless so it can be snapshotted outside a dialog window. */
@Composable
internal fun CountryPickerBody(
    query: TextFieldState,
    chosen: Set<String>,
    onToggle: (String) -> Unit
) {
    val countries = remember { allCountries() }
    val needle = query.text.toString().trim()
    // Chosen countries first, so what is already picked never hides below the fold.
    val shown = countries
        .filter { (code, name) -> needle.isEmpty() || name.contains(needle, ignoreCase = true) || code == needle.lowercase(Locale.ROOT) }
        .sortedByDescending { it.first in chosen }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            keyboardOptions = privateKeyboardOptions(),
            state = query,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.tor_country_search)) },
            lineLimits = TextFieldLineLimits.SingleLine
        )
        LazyColumn(Modifier.height(320.dp)) {
            items(shown, key = { it.first }) { (code, name) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onToggle(code) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = code in chosen, onCheckedChange = { onToggle(code) })
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = code.uppercase(Locale.ROOT),
                        style = MonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
