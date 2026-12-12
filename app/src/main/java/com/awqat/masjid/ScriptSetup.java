package com.awqat.masjid;

import static com.awqat.masjid.Ui.*;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Credentials stay in memory while editing. Never send the recovery key to the script. */
final class ScriptSetup {
    private final MainActivity activity;
    private final Ui ui;
    private final DriveBackups backups;
    private final Draft draft;
    private boolean confirming;

    private static final class Draft {
        String key = "";
        String url = "";
        boolean acknowledged;
    }

    ScriptSetup(MainActivity activity, Ui ui, DriveBackups backups) {
        this.activity = activity;
        this.ui = ui;
        this.backups = backups;
        draft = activity.getLastNonConfigurationInstance() instanceof Draft saved ? saved : new Draft();
    }

    Object retainDraft() { return draft.key.isEmpty() && draft.url.isEmpty() ? null : draft; }

    void dispose() {
        clearDraft();
        confirming = false;
    }

    private void clearDraft() {
        draft.key = "";
        draft.url = "";
        draft.acknowledged = false;
    }

    void render(LinearLayout parent, boolean editable) {
        int title = backups.scriptLinked() ? R.string.backup_script_paired : R.string.backup_script_title;
        TextView heading = ui.text(activity.getString(title), 14, SUB, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        ui.pad(heading, 3, 12, 6);
        parent.addView(heading);
        LinearLayout card = ui.card(parent);
        ui.pad(card, 12, 10, 10);
        if (backups.scriptLinked()) {
            clearDraft();
            linked(card, editable, confirming);
        } else {
            setup(card, editable);
        }
    }

    private void setup(LinearLayout card, boolean editable) {
        card.addView(ui.text(activity.getString(R.string.backup_script_hint), 13, SUB, false));
        card.addView(ui.text(activity.getString(R.string.backup_script_size), 12, SUB, false));
        EditText key = input(card, R.string.backup_script_recovery, draft.key, true, editable);
        TextView generate = button(R.string.backup_script_generate, editable,
                () -> key.setText(ScriptVault.newKey()));
        TextView recover = button(R.string.backup_script_copy_recovery, editable,
                () -> copy(draft.key));
        recover.setText(R.string.backup_script_copy_key);
        recover.setContentDescription(activity.getString(R.string.backup_script_copy_recovery));
        pair(card, generate, recover);
        TextView auth = button(R.string.backup_script_copy_auth, editable,
                () -> copy(ScriptVault.authKey(draft.key)));
        card.addView(auth);
        EditText url = input(card, R.string.backup_script_endpoint, draft.url, false, editable);
        CheckBox saved = new CheckBox(activity);
        saved.setMinHeight(ui.dp(TOUCH_TARGET_DP));
        saved.setText(R.string.backup_script_saved_key);
        saved.setTextSize(Ui.readableSize(13));
        saved.setChecked(draft.acknowledged);
        saved.setSaveEnabled(false);
        card.addView(saved);
        TextView connect = ui.button(activity.getString(R.string.backup_script_link), true, () -> {
            if (!ScriptVault.validKey(draft.key)) {
                key.setError(activity.getString(R.string.backup_script_bad_key));
            } else if (!ScriptDriveStorage.validEndpoint(draft.url)) {
                url.setError(activity.getString(R.string.backup_script_bad_url));
            } else if (draft.acknowledged && !backups.connectScript(draft.url, draft.key)) {
                activity.toast(activity.getString(R.string.backup_script_connection_error));
            }
        });
        card.addView(connect);
        Runnable update = () -> {
            boolean valid = editable && ScriptVault.validKey(draft.key);
            generate.setEnabled(editable && draft.key.isEmpty());
            recover.setEnabled(valid);
            auth.setEnabled(valid);
            saved.setEnabled(editable && !draft.key.isEmpty() && !draft.url.isEmpty());
            saved.setTextColor(saved.isEnabled() ? INK : SUB);
            saved.setButtonTintList(ColorStateList.valueOf(saved.isEnabled() ? ACCENT : SUB));
            connect.setEnabled(saved.isEnabled() && draft.acknowledged);
        };
        saved.setOnCheckedChangeListener((view, checked) -> {
            draft.acknowledged = checked;
            update.run();
        });
        TextWatcher edits = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                draft.key = key.getText().toString().trim();
                draft.url = url.getText().toString().trim();
                saved.setChecked(false);
                update.run();
            }
        };
        key.addTextChangedListener(edits);
        url.addTextChangedListener(edits);
        update.run();
    }

    private EditText input(LinearLayout card, int title, String initial, boolean secret, boolean enabled) {
        TextView label = ui.text(activity.getString(title), 13, INK, true);
        ui.pad(label, 0, 6, 4);
        card.addView(label);
        EditText field = new EditText(activity);
        field.setId(View.generateViewId());
        label.setLabelFor(field.getId());
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 29) field.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        field.setSingleLine(true);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_URI));
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        if (secret) field.setTransformationMethod(PasswordTransformationMethod.getInstance());
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(secret ? 128 : 1024)});
        field.setTextColor(INK);
        field.setTextSize(Ui.readableSize(13));
        field.setHintTextColor(SUB);
        if (secret) field.setHint(R.string.backup_script_enter_key);
        field.setText(initial);
        field.setEnabled(enabled);
        ui.field(field);
        ui.pad(field, 8, 5, 5);
        card.addView(field);
        ui.gap(card, 5);
        return field;
    }

    private void linked(LinearLayout card, boolean editable, boolean confirm) {
        confirming = confirm;
        card.removeAllViews();
        pair(card, button(R.string.backup_script_copy_recovery, editable, () -> copy(backups.scriptRecoveryKey())),
                button(R.string.backup_script_copy_url, editable, () -> copy(backups.scriptUrl())));
        if (!confirm) {
            card.addView(button(R.string.backup_script_unlink, editable, () -> linked(card, true, true)));
            return;
        }
        card.addView(ui.text(activity.getString(R.string.backup_script_unlink_warning), 13, SUB, false));
        pair(card, button(R.string.backup_script_cancel, editable, () -> linked(card, true, false)),
                button(R.string.backup_script_unlink_confirm, editable, () -> {
                    confirming = false;
                    backups.disconnectScript();
                }));
    }

    private TextView button(int label, boolean editable, Runnable action) {
        TextView view = ui.button(activity.getString(label), false, action);
        view.setEnabled(editable);
        return view;
    }

    private void pair(LinearLayout parent, View first, View second) {
        LinearLayout row = ui.row();
        ui.weighted(row, first);
        row.addView(new View(activity), new LinearLayout.LayoutParams(ui.dp(6), 1));
        ui.weighted(row, second);
        parent.addView(row);
        ui.gap(parent, 5);
    }

    private void copy(String value) {
        if (value.isEmpty()) {
            activity.toast(activity.getString(R.string.backup_script_secret_error));
            return;
        }
        ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
        ClipData clip = ClipData.newPlainText(activity.getString(R.string.app_name), value);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        clip.getDescription().setExtras(extras);
        try {
            if (clipboard == null) throw new IllegalStateException("Clipboard unavailable");
            clipboard.setPrimaryClip(clip);
            activity.toast(activity.getString(R.string.backup_script_copied));
        } catch (SecurityException | IllegalStateException denied) {
            activity.toast(activity.getString(R.string.backup_script_copy_failed));
        }
    }
}
