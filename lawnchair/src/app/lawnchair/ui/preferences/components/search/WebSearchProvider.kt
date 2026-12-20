package app.lawnchair.ui.preferences.components.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.lawnchair.preferences.PreferenceAdapter
import app.lawnchair.search.algorithms.engine.provider.web.CustomWebSearchProvider
import app.lawnchair.search.algorithms.engine.provider.web.SearXNGWebSearchProvider
import app.lawnchair.search.algorithms.engine.provider.web.WebSearchProvider
import app.lawnchair.ui.LawnchairAlertDialog
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.controls.ListPreferenceEntry
import app.lawnchair.ui.preferences.components.layout.DividerColumn
import app.lawnchair.ui.preferences.components.layout.PreferenceTemplate
import com.android.launcher3.R

@Composable
fun WebSearchProvider(
    adapter: PreferenceAdapter<WebSearchProvider>,
    nameAdapter: PreferenceAdapter<String>,
    urlAdapter: PreferenceAdapter<String>,
    suggestionsUrlAdapter: PreferenceAdapter<String>,
    searxngUrlAdapter: PreferenceAdapter<String>,
    searxngSuggestionsUrlAdapter: PreferenceAdapter<String>,
    modifier: Modifier = Modifier,
) {
    val entries = remember(nameAdapter.state.value) {
        WebSearchProvider.values().map { mode ->
            ListPreferenceEntry(
                value = mode,
                label = {
                    if (mode == CustomWebSearchProvider && nameAdapter.state.value.isNotBlank()) {
                        nameAdapter.state.value
                    } else {
                        stringResource(id = mode.label)
                    }
                },
            )
        }
    }

    DividerColumn(modifier) {
        ListPreference(
            adapter = adapter,
            entries = entries,
            label = stringResource(R.string.allapps_web_suggestion_provider_label),
        )
        when (adapter.state.value) {
            SearXNGWebSearchProvider -> {
                SearchPopupPreference(
                    title = stringResource(R.string.searxng_instance_url_label),
                    initialValue = searxngUrlAdapter.state.value,
                    placeholder = stringResource(R.string.searxng_instance_url_placeholder),
                    hint = stringResource(R.string.searxng_instance_url_hint),
                    onConfirm = { searxngUrlAdapter.onChange(it.trim()) },
                    isErrorCheck = { !SearXNGWebSearchProvider.isValidInstanceUrl(it) },
                )
                SearchPopupPreference(
                    title = stringResource(R.string.custom_search_suggestions_optional_label),
                    initialValue = searxngSuggestionsUrlAdapter.state.value,
                    placeholder = stringResource(R.string.custom_search_input_placeholder),
                    hint = SearXNGWebSearchProvider.buildSuggestionsUrlTemplate(searxngUrlAdapter.state.value)
                        ?: stringResource(R.string.searxng_suggestions_auto_hint),
                    onConfirm = { searxngSuggestionsUrlAdapter.onChange(it.trim()) },
                    isErrorCheck = { it.isNotEmpty() && !it.contains("%s") },
                )
            }

            CustomWebSearchProvider -> {
                SearchPopupPreference(
                    title = stringResource(R.string.custom_search_label),
                    initialValue = nameAdapter.state.value,
                    placeholder = stringResource(R.string.custom),
                    onConfirm = nameAdapter::onChange,
                    isErrorCheck = { it.isEmpty() },
                )
                SearchPopupPreference(
                    title = stringResource(R.string.custom_search_url),
                    initialValue = urlAdapter.state.value,
                    placeholder = stringResource(R.string.custom_search_input_placeholder),
                    hint = stringResource(R.string.custom_search_input_hint),
                    onConfirm = urlAdapter::onChange,
                    modifier = Modifier,
                )
                SearchPopupPreference(
                    title = stringResource(R.string.custom_search_suggestions_optional_label),
                    initialValue = suggestionsUrlAdapter.state.value,
                    placeholder = stringResource(R.string.custom_search_input_placeholder),
                    hint = stringResource(R.string.custom_search_suggestions_hint),
                    onConfirm = { suggestionsUrlAdapter.onChange(it.trim()) },
                    isErrorCheck = { it.isNotEmpty() && !it.contains("%s") },
                    modifier = Modifier,
                )
            }

            else -> {}
        }
    }
}

@Composable
fun SearchPopupPreference(
    title: String,
    initialValue: String,
    placeholder: String,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    isErrorCheck: (String) -> Boolean = { it.isEmpty() || !it.contains("%s") },
) {
    var showPopup by remember { mutableStateOf(false) }
    var value by remember(initialValue, showPopup) { mutableStateOf(TextFieldValue(initialValue)) }

    if (showPopup) {
        val hasError = isErrorCheck(value.text)
        LawnchairAlertDialog(
            onDismissRequest = { showPopup = false },
            confirmButton = {
                Button(
                    onClick = {
                        showPopup = false
                        onConfirm(value.text)
                    },
                    enabled = !hasError,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(id = android.R.string.ok))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showPopup = false
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(id = android.R.string.cancel))
                }
            },
            title = {
                Text(title)
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = hasError,
                        placeholder = {
                            Text(placeholder)
                        },
                    )
                    if (hint != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(hint)
                    }
                }
            },
        )
    }

    PreferenceTemplate(
        modifier = modifier,
        onClick = {
            showPopup = true
        },
        contentModifier = Modifier
            .fillMaxHeight(),
        title = { Text(text = title) },
        description = if (initialValue.isNotEmpty()) {
            { Text(initialValue) }
        } else {
            null
        },
    )
}
