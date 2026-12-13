package app.lawnchair.allapps.views

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lawnchair.search.adapter.EXTRA_UNIT_FROM_ID
import app.lawnchair.search.adapter.EXTRA_UNIT_INPUT_VALUE
import app.lawnchair.search.adapter.EXTRA_UNIT_TO_ID
import app.lawnchair.search.adapter.SearchTargetCompat
import app.lawnchair.search.algorithms.data.UnitConversion
import app.lawnchair.search.algorithms.data.UnitConverter
import app.lawnchair.search.algorithms.data.UnitDef
import app.lawnchair.theme.color.tokens.ColorTokens
import app.lawnchair.ui.theme.LawnchairTheme
import com.android.launcher3.R
import com.android.launcher3.util.MSDLPlayerWrapper
import com.google.android.msdl.data.model.MSDLToken

class SearchResultUnitConverter @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr),
    SearchResultView {

    private var flags = 0
    override val isQuickLaunch: Boolean
        get() = hasFlag(flags, SearchResultView.FLAG_QUICK_LAUNCH)
    override val titleText: CharSequence? = null

    private var boundConversion by mutableStateOf<UnitConversion?>(null)
    private var activeCopyPayload: String? = null
    private lateinit var composeView: ComposeView

    override fun onFinishInflate() {
        super.onFinishInflate()
        composeView = findViewById(R.id.unit_converter_compose)
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        composeView.setContent {
            LawnchairTheme {
                boundConversion?.let { conversion ->
                    UnitConverterCard(
                        conversion = conversion,
                        onCopyPayloadChange = { activeCopyPayload = it },
                    )
                }
            }
        }
    }

    override fun launch(): Boolean {
        val payload = activeCopyPayload ?: return false
        MSDLPlayerWrapper.INSTANCE.get(context).playToken(MSDLToken.SUCCESS)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("unit_conversion", payload))
        Toast.makeText(
            context,
            context.getString(R.string.unit_converter_copied, payload),
            Toast.LENGTH_SHORT,
        ).show()
        return true
    }

    override fun bind(
        target: SearchTargetCompat,
        shortcuts: List<SearchTargetCompat>,
    ) {
        flags = getFlags(target.extras)
        val extras = target.extras
        val value = extras.getDouble(EXTRA_UNIT_INPUT_VALUE, Double.NaN)
        val fromUnit = extras.getString(EXTRA_UNIT_FROM_ID)?.let { UnitConverter.findById(it) }
        val toUnit = extras.getString(EXTRA_UNIT_TO_ID)?.let { UnitConverter.findById(it) }

        boundConversion = if (!value.isNaN() && fromUnit != null && toUnit != null) {
            UnitConversion(
                inputValue = value,
                fromUnit = fromUnit,
                toUnit = toUnit,
            )
        } else {
            null
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnitConverterCard(
    conversion: UnitConversion,
    onCopyPayloadChange: (String) -> Unit,
) {
    val context = LocalContext.current
    val msdlPlayer = remember(context) { MSDLPlayerWrapper.INSTANCE.get(context) }

    var fromUnit by remember(conversion) { mutableStateOf(conversion.fromUnit) }
    var toUnit by remember(conversion) { mutableStateOf(conversion.toUnit) }
    val categoryUnits = remember(conversion.category) { UnitConverter.unitsFor(conversion.category) }

    val activeConversion = UnitConversion(
        inputValue = conversion.inputValue,
        fromUnit = fromUnit,
        toUnit = toUnit,
    )
    val formattedInput = UnitConverter.formatValue(activeConversion.inputValue)
    val formattedOutput = UnitConverter.formatValue(activeConversion.convert())
    val copyPayload = "$formattedOutput ${toUnit.symbol}"
    onCopyPayloadChange(copyPayload)

    fun copyResult() {
        msdlPlayer.playToken(MSDLToken.SUCCESS)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("unit_conversion", copyPayload))
        Toast.makeText(
            context,
            context.getString(R.string.unit_converter_copied, copyPayload),
            Toast.LENGTH_SHORT,
        ).show()
    }

    val pillBg = remember(context, MaterialTheme.colorScheme.background) {
        Color(ColorTokens.ColorBackground.resolveColor(context))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top row: category chip + swap & copy buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = CircleShape,
                color = pillBg,
            ) {
                Text(
                    text = stringResource(id = conversion.category.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(pillBg)
                        .clickable(role = Role.Button) {
                            msdlPlayer.playToken(MSDLToken.TAP_MEDIUM_EMPHASIS)
                            val prevFrom = fromUnit
                            fromUnit = toUnit
                            toUnit = prevFrom
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapVert,
                        contentDescription = stringResource(id = R.string.unit_converter_swap),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(pillBg)
                        .clickable(role = Role.Button) { copyResult() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(id = R.string.unit_converter_copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Input expression
        Text(
            text = "$formattedInput ${fromUnit.symbol} (${fromUnit.name}) =",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        // Main result + M3E target unit dropdown pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = formattedOutput,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { copyResult() },
            )

            TargetUnitDropdownPill(
                selectedUnit = toUnit,
                units = categoryUnits,
                onSelectUnit = { selected ->
                    toUnit = selected
                },
                msdlPlayer = msdlPlayer,
            )
        }

        // Target unit full name
        Text(
            text = toUnit.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TargetUnitDropdownPill(
    selectedUnit: UnitDef,
    units: List<UnitDef>,
    onSelectUnit: (UnitDef) -> Unit,
    msdlPlayer: MSDLPlayerWrapper,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (menuExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "unitPillChevron",
    )

    Box {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable {
                    msdlPlayer.playToken(MSDLToken.TAP_LOW_EMPHASIS)
                    menuExpanded = true
                }
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = selectedUnit.symbol,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronRotation),
            )
        }

        DropdownMenuPopup(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShape(0, 1),
                containerColor = MenuDefaults.groupStandardContainerColor,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                units.forEachIndexed { index, unit ->
                    val isSelected = unit.id == selectedUnit.id
                    SelectableDropdownMenuItem(
                        selected = isSelected,
                        onClick = {
                            msdlPlayer.playToken(MSDLToken.TAP_LOW_EMPHASIS)
                            onSelectUnit(unit)
                            menuExpanded = false
                        },
                        text = {
                            Text(text = "${unit.name} (${unit.symbol})")
                        },
                        shapes = MenuDefaults.itemShape(index, units.size),
                        colors = MenuDefaults.selectableItemColors(),
                        selectedLeadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                            )
                        },
                    )
                }
            }
        }
    }
}
