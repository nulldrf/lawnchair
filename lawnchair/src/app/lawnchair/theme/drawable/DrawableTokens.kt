package app.lawnchair.theme.drawable

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import app.lawnchair.blur.GlassSurface
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.theme.blur.BlurTokens
import app.lawnchair.theme.blur.asGlassLayer
import app.lawnchair.theme.blur.withBlur
import app.lawnchair.theme.blur.withContentBlur
import app.lawnchair.theme.color.tokens.AllAppsTabColors
import app.lawnchair.theme.color.tokens.ColorTokens
import com.android.launcher3.R
import kotlin.math.roundToInt

object DrawableTokens {

    @JvmField
    val BgCellLayout = ResourceDrawableToken<Drawable>(R.drawable.bg_celllayout)
        .setTint(ColorTokens.ColorAccent)

    @JvmField
    val BgOverviewClearAllButton = ResourceDrawableToken<RippleDrawable>(R.drawable.overview_action_button_background)
        .mutate { context, scheme, uiColorMode ->
            val background = getDrawable(0) as? GradientDrawable
            background?.setColor(ColorTokens.SurfaceBrightColor.resolveColor(context, scheme, uiColorMode))
        }
        .asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val BgWidgetsFullSheet = ResourceDrawableToken<GradientDrawable>(R.drawable.bg_widgets_full_sheet)
        .setColor(ColorTokens.ColorBackground)
        .withContentBlur(GlassSurface.WIDGETS)

    @JvmField
    val BgWidgetsSearchbox = ResourceDrawableToken<GradientDrawable>(R.drawable.bg_widgets_searchbox)
        .setColor(ColorTokens.Surface)
        .asGlassLayer(GlassSurface.WIDGETS)

    @JvmField
    val DropTargetBackground = ResourceDrawableToken<Drawable>(R.drawable.drop_target_background)
        .setTint(ColorTokens.WorkspaceAccentColor)

    @JvmField
    val MiddleItemPrimary = ResourceDrawableToken<GradientDrawable>(R.drawable.middle_item_primary)
        .setColor(ColorTokens.PopupColorPrimary)
        .withContentBlur(GlassSurface.POPUPS)

    /** The icon row at the top of app popups. */
    @JvmField
    val PopupBackground = ResourceDrawableToken<GradientDrawable>(R.drawable.popup_background)
        .withContentBlur(GlassSurface.POPUPS)

    /** The arrow under app popups. Resolves to glass with popups on; the arrow keeps its own fill otherwise. */
    @JvmField
    val PopupArrowBackground = NewDrawable { _, _, _ -> GradientDrawable() }
        .withContentBlur(GlassSurface.POPUPS)

    @JvmField
    val PopupItemBackgroundBorderless = AttributeDrawableToken<Drawable>(android.R.attr.selectableItemBackgroundBorderless)
        .mutate { context, scheme, uiColorMode ->
            if (this is RippleDrawable) {
                val color = ColorTokens.PopupColorTertiary.resolveColor(context, scheme, uiColorMode)
                setColor(ColorStateList.valueOf(color))
            }
        }

    @JvmField
    val RoundRectFolder = NewDrawable { context, scheme, uiColorMode ->
        val drawable = (AppCompatResources.getDrawable(context, R.drawable.round_rect_folder) as GradientDrawable)
            .mutate() as GradientDrawable
        val prefs2 = PreferenceManager2.getInstance(context)
        val colorOption = prefs2.folderColor.firstCached()
        val customColor = colorOption.colorPreferenceEntry.lightColor.invoke(context)
        val color = if (customColor != 0) {
            customColor
        } else {
            ColorTokens.FolderBackgroundColor.resolveColor(context, scheme, uiColorMode)
        }

        drawable.setColor(color)
        drawable
    }
        .withContentBlur(GlassSurface.FOLDERS)

    @JvmField
    val RoundRectPrimary = ResourceDrawableToken<GradientDrawable>(R.drawable.round_rect_primary)
        .setColor(ColorTokens.ColorPrimary)
        .withContentBlur(GlassSurface.POPUPS)

    @JvmField
    val SingleItemPrimary = ResourceDrawableToken<GradientDrawable>(R.drawable.single_item_primary)
        .setColor(ColorTokens.PopupColorPrimary)
        .withContentBlur(GlassSurface.POPUPS)

    @JvmField
    val TaskMenuItemBg = ResourceDrawableToken<GradientDrawable>(R.drawable.task_menu_item_bg)
        .setColor(ColorTokens.SurfaceBrightColor)
        .withBlur(GlassSurface.POPUPS)

    @JvmField
    val WidgetsBottomSheetBackground = ResourceDrawableToken<GradientDrawable>(R.drawable.bg_rounded_corner_bottom_sheet)
        .setColor(ColorTokens.Surface)
        .withContentBlur(GlassSurface.WIDGETS)

    @JvmField
    val WidgetsListBackground = NewDrawable { context, scheme, uiColorMode ->
        val list = StateListDrawable()
        list.setEnterFadeDuration(100)

        val unselected = AppCompatResources.getDrawable(
            context,
            R.drawable.bg_widgets_header,
        )
        unselected?.setTint(widgetLayer(context, ColorTokens.Surface.resolveColor(context, scheme, uiColorMode)))

        val selected = AppCompatResources.getDrawable(
            context,
            R.drawable.bg_widgets_header,
        )
        selected?.setTint(widgetLayer(context, ColorTokens.WidgetListRowColor.resolveColor(context, scheme, uiColorMode)))

        list.addState(intArrayOf(-android.R.attr.state_selected), unselected)
        list.addState(intArrayOf(android.R.attr.state_selected), selected)

        list
    }

    @JvmField
    val WidgetsContentBackground = NewDrawable { context, scheme, uiColorMode ->
        val list = StateListDrawable()
        list.setEnterFadeDuration(100)

        val unselected = AppCompatResources.getDrawable(
            context,
            R.drawable.bg_widgets_content,
        )
        unselected?.setTint(widgetLayer(context, ColorTokens.Surface.resolveColor(context, scheme, uiColorMode)))

        val selected = AppCompatResources.getDrawable(
            context,
            R.drawable.bg_widgets_content,
        )
        selected?.setTint(widgetLayer(context, ColorTokens.WidgetListRowColor.resolveColor(context, scheme, uiColorMode)))

        list.addState(intArrayOf(-android.R.attr.state_selected), unselected)
        list.addState(intArrayOf(android.R.attr.state_selected), selected)

        list
    }

    @JvmField
    val WidgetsRecommendationBackground = ResourceDrawableToken<GradientDrawable>(R.drawable.widgets_surface_background)
        .mutate { context, scheme, uiColorMode ->
            setColor(widgetLayer(context, ColorTokens.WidgetListRowColor.resolveColor(context, scheme, uiColorMode)))
        }

    @JvmField
    val WidgetResizeFrame = ResourceDrawableToken<GradientDrawable>(R.drawable.widget_resize_frame)
        .setTint(ColorTokens.WorkspaceAccentColor)

    @JvmField
    val WidgetReconfigureButton = ResourceDrawableToken<LayerDrawable>(R.drawable.widget_reconfigure_button_frame)
        .mutate { context, scheme, uiColorMode ->
            val bg = getDrawable(0) as? GradientDrawable
            bg?.setColor(ColorTokens.PrimaryButton.resolveColor(context, scheme, uiColorMode))
            val icon = getDrawable(1)
            icon?.setTint(ColorTokens.TextColorPrimaryInverse.resolveColor(context, scheme, uiColorMode))
        }

    @JvmField
    val BottomSheetDragHandle = ResourceDrawableToken<GradientDrawable>(R.drawable.bg_rounded_corner_bottom_sheet_handle)
        .setColor(ColorTokens.TextColorSecondary)

    @JvmField
    val WidgetPickerCollapseHandle = ResourceDrawableToken<GradientDrawable>(R.drawable.widget_picker_collapse_handle)
        .setColor(ColorTokens.TextColorSecondary)

    @JvmField
    val WidgetsListExpandButton = ResourceDrawableToken<InsetDrawable>(R.drawable.widgets_list_expand_button_background)
        .mutate { context, scheme, uiColorMode ->
            val ripple = drawable as? RippleDrawable
            val shape = ripple?.getDrawable(0) as? GradientDrawable
            shape?.setColor(ColorTokens.SurfaceContainerHighest.resolveColor(context, scheme, uiColorMode))
        }

    @JvmField
    val ArrowTipBackground = ResourceDrawableToken<GradientDrawable>(R.drawable.arrow_toast_rounded_background)
        .setColor(ColorTokens.ColorAccent)

    @JvmField
    val TooltipFrame = ResourceDrawableToken<GradientDrawable>(R.drawable.tooltip_frame)
        .setColor(ColorTokens.ColorBackground)

    @JvmField
    val PendingWidgetBg = ResourceDrawableToken<InsetDrawable>(R.drawable.pending_widget_bg)
        .mutate { context, scheme, uiColorMode ->
            (drawable as? GradientDrawable)?.setColor(
                ColorTokens.ColorPrimary.resolveColor(context, scheme, uiColorMode),
            )
        }

    @JvmField
    val EditModePageStripItem = NewDrawable { context, scheme, uiColorMode ->
        val list = StateListDrawable()
        list.setEnterFadeDuration(100)
        list.setExitFadeDuration(100)

        val selected = (AppCompatResources.getDrawable(context, R.drawable.bg_edit_mode_page_strip_item_default) as? GradientDrawable)
            ?.mutate() as? GradientDrawable
        val strokePx = (2f * context.resources.displayMetrics.density).roundToInt()
        selected?.setStroke(strokePx, ColorTokens.ColorAccent.resolveColor(context, scheme, uiColorMode))

        val unselected = AppCompatResources.getDrawable(
            context,
            R.drawable.bg_edit_mode_page_strip_item_unselected,
        )

        list.addState(intArrayOf(android.R.attr.state_selected), selected)
        list.addState(intArrayOf(), unselected)

        list
    }.asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val SplitInstructionsBackground = ResourceDrawableToken<GradientDrawable>(R.drawable.split_instructions_background)
        .setColor(ColorTokens.PrimaryButton)

    @JvmField
    val WellbeingToastBackground = ResourceDrawableToken<GradientDrawable>(R.drawable.bg_wellbeing_toast)
        .setColor(ColorTokens.Accent2_200)

    @JvmField
    val TaskThumbnailHeaderBg = ResourceDrawableToken<GradientDrawable>(R.drawable.task_thumbnail_header_bg)
        .setColor(ColorTokens.SurfaceContainerHighest)

    @JvmField
    val AllAppsTabsBackground = NewDrawable { context, scheme, uiColorMode ->
        val res = context.resources
        val radius = res.getDimension(R.dimen.all_apps_header_pill_corner_radius)
        val insetH = res.getDimensionPixelSize(R.dimen.all_apps_tabs_focus_horizontal_inset)
        val insetV = res.getDimensionPixelSize(R.dimen.all_apps_tabs_focus_vertical_inset)
        val focusBorder = res.getDimensionPixelSize(R.dimen.all_apps_tabs_focus_border)
        val focusPadding = res.getDimensionPixelSize(R.dimen.all_apps_tabs_focus_padding)

        val selectedColor = AllAppsTabColors.selectedBackground(context, scheme, uiColorMode)
        val selectedTextColor = AllAppsTabColors.selectedText(context, scheme, uiColorMode)
        val unselectedColor = ColorTokens.Surface.resolveColor(context, scheme, uiColorMode)
        val surfaceDimColor = ColorTokens.SurfaceDimColor.resolveColor(context, scheme, uiColorMode)
        val unselectedRipple = ColorStateList.valueOf(ColorUtils.setAlphaComponent(selectedColor, 0x2E))
        val selectedRipple = ColorStateList.valueOf(ColorUtils.setAlphaComponent(selectedTextColor, 0x2E))

        fun pill(color: Int, cornerRadius: Float = radius): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            this.cornerRadius = cornerRadius
            setColor(color)
        }

        fun normalState(color: Int, rippleColor: ColorStateList): Drawable {
            val content = pill(color, radius)
            val mask = pill(android.graphics.Color.WHITE, radius)
            val ripple = RippleDrawable(rippleColor, content, mask)
            return InsetDrawable(ripple, insetH, insetV, insetH, insetV)
        }

        fun focusedState(fillColor: Int): Drawable {
            val outer = pill(selectedColor, radius)
            val inner = pill(fillColor, (radius - focusBorder).coerceAtLeast(0f)).apply {
                setStroke(focusPadding, surfaceDimColor)
            }
            return LayerDrawable(arrayOf(outer, inner)).apply {
                setLayerInset(1, focusBorder, focusBorder, focusBorder, focusBorder)
            }
        }

        StateListDrawable().apply {
            setEnterFadeDuration(100)
            setExitFadeDuration(100)
            addState(
                intArrayOf(
                    android.R.attr.state_focused,
                    -android.R.attr.state_pressed,
                    -android.R.attr.state_selected,
                ),
                focusedState(unselectedColor),
            )
            addState(
                intArrayOf(
                    android.R.attr.state_focused,
                    -android.R.attr.state_pressed,
                    android.R.attr.state_selected,
                ),
                focusedState(selectedColor),
            )
            addState(
                intArrayOf(-android.R.attr.state_selected),
                normalState(unselectedColor, unselectedRipple),
            )
            addState(
                intArrayOf(android.R.attr.state_selected),
                normalState(selectedColor, selectedRipple),
            )
        }
    }.asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val AllAppsTabsMaskDrawable = NewDrawable { context, scheme, uiColorMode ->
        val mask = GradientDrawable()
        val radius = context.resources.getDimension(R.dimen.all_apps_header_pill_corner_radius)
        mask.cornerRadius = radius
        mask.setColor(ColorTokens.FocusHighlight.resolveColor(context, scheme, uiColorMode))

        mask
    }

    @JvmField
    val WorkAppsToggleBackground = NewDrawable { context, scheme, uiColorMode ->
        val list = StateListDrawable()

        val disabled = AppCompatResources.getDrawable(
            context,
            R.drawable.work_apps_toggle_background_shape,
        )

        val enabled = AppCompatResources.getDrawable(
            context,
            R.drawable.work_apps_toggle_background_shape,
        ) as GradientDrawable
        enabled.setColor(AllAppsTabColors.selectedBackground(context, scheme, uiColorMode))

        list.addState(intArrayOf(-android.R.attr.state_enabled), disabled)
        list.addState(intArrayOf(), enabled)

        list
    }.asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val WorkCard = ResourceDrawableToken<GradientDrawable>(R.drawable.work_card)
        .setColor(ColorTokens.SurfaceContainerHighest)
        .asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val WorkFabBackground = ResourceDrawableToken<RippleDrawable>(R.drawable.work_mode_fab_background)
        .mutate { context, scheme, uiColorMode ->
            val background = getDrawable(0) as? GradientDrawable
            background?.setColor(ColorTokens.PrimaryButton.resolveColor(context, scheme, uiColorMode))
        }
        .asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val WorkSchedulerBackground = ResourceDrawableToken<RippleDrawable>(R.drawable.work_scheduler_background)
        .mutate { context, scheme, uiColorMode ->
            val background = getDrawable(0) as? GradientDrawable
            background?.setColor(ColorTokens.PrimaryButton.resolveColor(context, scheme, uiColorMode))
        }
        .asGlassLayer(GlassSurface.DRAWER)

    @JvmField
    val WorkAppsPausedActionButton = ResourceDrawableToken<RippleDrawable>(R.drawable.bg_work_apps_paused_action_button)
        .mutate { context, scheme, uiColorMode ->
            val strokeWidth = context.resources.getDimensionPixelSize(R.dimen.work_apps_paused_button_stroke)
            val strokeColor = ColorTokens.PrimaryButton.resolveColor(context, scheme, uiColorMode)
            val background = findDrawableByLayerId(android.R.id.background) as? GradientDrawable
            background?.setStroke(strokeWidth, strokeColor)
        }

    /** Rows and cards in the widget picker are layers on the glass sheet: no blur of their own. */
    private fun widgetLayer(context: Context, color: Int) = BlurTokens.glassLayerColor(context, GlassSurface.WIDGETS, color)

    @JvmField
    val WidgetAddButtonBackground = ResourceDrawableToken<InsetDrawable>(R.drawable.widget_cell_add_button_background)
        .setTint(ColorTokens.WidgetAddButtonBackgroundColor)
        .asGlassLayer(GlassSurface.WIDGETS)
}
