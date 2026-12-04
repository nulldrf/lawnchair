/*
 * Copyright (C) 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.widget.picker.search;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.ExtendedEditText;
import com.android.launcher3.R;

import app.lawnchair.font.FontManager;
import app.lawnchair.theme.color.tokens.ColorTokens;
import app.lawnchair.theme.drawable.DrawableTokens;
import app.lawnchair.util.EditTextExtensions;

/**
 * View for a search bar with an edit text with a cancel button.
 */
public class LauncherWidgetsSearchBar extends LinearLayout implements WidgetsSearchBar {
    private WidgetsSearchBarController mController;
    private ExtendedEditText mEditText;
    private ImageButton mCancelButton;

    public LauncherWidgetsSearchBar(Context context) {
        this(context, null, 0);
    }

    public LauncherWidgetsSearchBar(@NonNull Context context,
            @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LauncherWidgetsSearchBar(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void initialize(WidgetsSearchDataProvider dataProvider,
            SearchModeListener searchModeListener) {
        mController = new WidgetsSearchBarController(
                new SimpleWidgetsSearchAlgorithm(dataProvider),
                mEditText, mCancelButton, searchModeListener);
    }

    @Override
    public void reset() {
        mController.clearSearchResult();
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        mEditText = findViewById(R.id.widgets_search_bar_edit_text);
        mCancelButton = findViewById(R.id.widgets_search_cancel_button);
        setBackground(DrawableTokens.BgWidgetsSearchbox.resolve(getContext()));

        int primaryTextColor = ColorTokens.TextColorPrimary.resolveColor(getContext());
        int secondaryTextColor = ColorTokens.TextColorSecondary.resolveColor(getContext());
        int accentColor = ColorTokens.ColorAccent.resolveColor(getContext());
        mEditText.setTextColor(primaryTextColor);
        mEditText.setHintTextColor(secondaryTextColor);
        mEditText.setCompoundDrawableTintList(ColorStateList.valueOf(secondaryTextColor));
        EditTextExtensions.setCursorColor(mEditText, accentColor);
        EditTextExtensions.setTextSelectHandleColor(mEditText, accentColor);
        if (mCancelButton != null) {
            mCancelButton.setImageTintList(ColorStateList.valueOf(secondaryTextColor));
        }

        FontManager fontManager = FontManager.INSTANCE.get(getContext());
        fontManager.setCustomFont(mEditText, R.id.font_body_medium);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mController.onDestroy();
    }

    @Override
    public boolean isSearchBarFocused() {
        return mEditText.isFocused();
    }

    @Override
    public void clearSearchBarFocus() {
        mController.clearFocus();
    }
}
