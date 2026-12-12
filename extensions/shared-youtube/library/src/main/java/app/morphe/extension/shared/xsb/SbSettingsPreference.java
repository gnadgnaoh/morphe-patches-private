package app.morphe.extension.shared.xsb;

import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;

import app.morphe.extension.shared.Logger;

/**
 * Opens the SponsorBlock settings screen.
 */
@SuppressWarnings({"deprecation", "unused"})
public class SbSettingsPreference extends Preference {
    {
        setOnPreferenceClickListener(pref -> {
            try {
                SbSettingsDialog.show(pref.getContext());
            } catch (Exception ex) {
                Logger.printException(() -> "Cannot open SponsorBlock settings", ex);
            }
            return true;
        });
    }

    public SbSettingsPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public SbSettingsPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public SbSettingsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public SbSettingsPreference(Context context) {
        super(context);
    }
}
