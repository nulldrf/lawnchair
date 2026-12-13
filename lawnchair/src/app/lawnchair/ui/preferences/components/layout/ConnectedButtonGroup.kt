package app.lawnchair.ui.preferences.components.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

/**
 * Single-select Material 3 Expressive connected button group.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectedButtonGroup(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 48.dp,
    colors: ToggleButtonColors = ToggleButtonDefaults.colors(),
    textStyle: TextStyle? = null,
    leadingIcons: (@Composable (index: Int, selected: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }
    val horizontalPadding = if (leadingIcons != null) 8.dp else 12.dp
    val resolvedTextStyle = textStyle ?: if (leadingIcons != null && options.size >= 3) {
        MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp)
    } else {
        MaterialTheme.typography.titleMedium
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, label ->
            val isSelected = selectedIndex == index
            ToggleButton(
                checked = isSelected,
                onCheckedChange = {
                    if (!isSelected) {
                        msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                        onSelect(index)
                    }
                },
                colors = colors,
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = minHeight)
                    .semantics { role = Role.RadioButton },
            ) {
                if (leadingIcons != null) {
                    leadingIcons(index, isSelected)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    style = resolvedTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
