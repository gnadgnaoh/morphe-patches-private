/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/2618
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.settings.preference;

import static app.morphe.extension.shared.StringRef.str;

import android.content.Context;
import android.preference.PreferenceManager;
import android.util.AttributeSet;

import app.morphe.extension.shared.patches.PoTokenProviderPatch;

@SuppressWarnings({"deprecation", "unused"})
public class ExternalPoTokenProviderPreference extends BooleanSettingPreference {

    /**
     * Callback when the app is resumed. Used to show the provider after one is installed.
     */
    private final PreferenceResumeCallbacks resumeCallbacks = new PreferenceResumeCallbacks(this, this::updateUI);

    @Override
    protected void onAttachedToHierarchy(PreferenceManager preferenceManager) {
        super.onAttachedToHierarchy(preferenceManager);
        updateUI();
        resumeCallbacks.register();
    }

    @Override
    protected void onPrepareForRemoval() {
        super.onPrepareForRemoval();
        resumeCallbacks.unregister();
    }

    private void updateUI() {
        setSummary(str(PoTokenProviderPatch.getProviderSummaryKey()));
    }

    public ExternalPoTokenProviderPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public ExternalPoTokenProviderPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public ExternalPoTokenProviderPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ExternalPoTokenProviderPreference(Context context) {
        super(context);
    }
}
