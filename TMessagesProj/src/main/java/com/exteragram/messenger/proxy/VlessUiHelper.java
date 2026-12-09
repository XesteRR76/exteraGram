package com.exteragram.messenger.proxy;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.CameraScanActivity;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.OutlineTextContainerView;
import org.telegram.utils.proxy.ProxySettings;

import java.util.List;
import java.util.Locale;

/**
 * Reusable native Android UI helpers and dynamic form panel for VLESS configuration,
 * 3-stage diagnostics probe, batch/JSON/QR import, and redacted telemetry display.
 */
public final class VlessUiHelper {

    private static final String[] TRANSPORTS = {"raw", "xhttp"};
    private static final String[] SECURITIES = {"tls", "reality"};
    private static final String[] FLOWS = {"", "xtls-rprx-vision"};
    private static final String[] XHTTP_MODES = {"auto", "packet-up", "stream-up", "stream-one"};
    private static final String[] FINGERPRINTS = {"chrome", "firefox", "safari", "ios", "android", "edge", "random", "randomized", ""};

    private VlessUiHelper() {
    }

    public interface ImportCallback {
        void onImported(VlessProfile profile);
    }

    public static final class VlessEditorPanel extends LinearLayout {

        private final BaseFragment fragment;
        private VlessProfile backingProfile = VlessProfile.createDefault();

        private TextSettingsCell pasteVlessCell;
        private TextSettingsCell importJsonCell;
        private TextSettingsCell scanQrCell;
        private TextSettingsCell batchImportCell;

        private OutlineTextContainerView uuidContainer;
        private EditTextBoldCursor uuidField;
        private OutlineTextContainerView encryptionContainer;
        private EditTextBoldCursor encryptionField;

        private TextSettingsCell transportSelectorCell;
        private TextSettingsCell securitySelectorCell;
        private TextSettingsCell flowSelectorCell;
        private TextSettingsCell modeSelectorCell;
        private TextSettingsCell fpSelectorCell;

        private OutlineTextContainerView xhttpHostContainer;
        private EditTextBoldCursor xhttpHostField;
        private OutlineTextContainerView xhttpPathContainer;
        private EditTextBoldCursor xhttpPathField;
        private OutlineTextContainerView xhttpExtraContainer;
        private EditTextBoldCursor xhttpExtraField;

        private OutlineTextContainerView sniContainer;
        private EditTextBoldCursor sniField;
        private OutlineTextContainerView fpCustomContainer;
        private EditTextBoldCursor fpCustomField;
        private OutlineTextContainerView alpnContainer;
        private EditTextBoldCursor alpnField;
        private OutlineTextContainerView pcsContainer;
        private EditTextBoldCursor pcsField;
        private OutlineTextContainerView vcnContainer;
        private EditTextBoldCursor vcnField;
        private OutlineTextContainerView pbkContainer;
        private EditTextBoldCursor pbkField;
        private OutlineTextContainerView sidContainer;
        private EditTextBoldCursor sidField;
        private OutlineTextContainerView spxContainer;
        private EditTextBoldCursor spxField;
        private TextSettingsCell fragModeSelectorCell;
        private OutlineTextContainerView fragPacketsContainer;
        private EditTextBoldCursor fragPacketsField;
        private OutlineTextContainerView fragLengthContainer;
        private EditTextBoldCursor fragLengthField;
        private OutlineTextContainerView fragDelayContainer;
        private EditTextBoldCursor fragDelayField;
        private OutlineTextContainerView fragMaxSplitContainer;
        private EditTextBoldCursor fragMaxSplitField;
        private OutlineTextContainerView fmRawContainer;
        private EditTextBoldCursor fmRawField;

        private TextView errorView;
        private TextView warningView;

        private TextSettingsCell testConnectionCell;
        private TextSettingsCell diagnosticsCell;
        private TextInfoPrivacyCell scopeNoticeCell;

        private final Runnable onValidityChanged;
        private final ImportCallback onImportedFromExternal;

        private String selectedTransport = "raw";
        private String selectedSecurity = "reality";
        private String selectedFlow = "";
        private String selectedMode = "auto";
        private String selectedFragMode = VlessProfile.FRAG_MODE_OFF;
        private boolean suppressUpdates;

        public VlessEditorPanel(@NonNull BaseFragment fragment, @NonNull Runnable onValidityChanged, @NonNull ImportCallback onImportedFromExternal) {
            super(fragment.getParentActivity());
            this.fragment = fragment;
            this.onValidityChanged = onValidityChanged;
            this.onImportedFromExternal = onImportedFromExternal;
            setOrientation(VERTICAL);
            buildViews(fragment.getParentActivity());
        }

        private void buildViews(Context context) {
            suppressUpdates = true;
            try {
            pasteVlessCell = createActionCell(context, LocaleController.getString(R.string.VlessPasteLinkOrBatch), true);
            pasteVlessCell.setOnClickListener(v -> handleClipboardPaste());
            addView(pasteVlessCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            importJsonCell = createActionCell(context, LocaleController.getString(R.string.VlessImportJson), true);
            importJsonCell.setOnClickListener(v -> showSingleImportDialog());
            addView(importJsonCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            scanQrCell = createActionCell(context, LocaleController.getString(R.string.VlessScanQr), true);
            scanQrCell.setOnClickListener(v -> launchQrScanner());
            addView(scanQrCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            batchImportCell = createActionCell(context, LocaleController.getString(R.string.VlessBatchImport), false);
            batchImportCell.setOnClickListener(v -> showBatchImportDialog(fragment, null));
            addView(batchImportCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));

            uuidContainer = new OutlineTextContainerView(context);
            uuidField = createEditField(context, uuidContainer, LocaleController.getString(R.string.VlessUuid), true);
            addFieldView(uuidContainer, 12);

            encryptionContainer = new OutlineTextContainerView(context);
            encryptionField = createEditField(context, encryptionContainer, LocaleController.getString(R.string.VlessEncryption), false);
            encryptionField.setText("none");
            addFieldView(encryptionContainer, 12);

            transportSelectorCell = createSelectorCell(context, LocaleController.getString(R.string.VlessTransport), formatTransport(selectedTransport));
            transportSelectorCell.setOnClickListener(v -> cycleOrPickOption(
                    LocaleController.getString(R.string.VlessTransport),
                    new String[]{"TCP / RAW", "XHTTP (splithttp)"},
                    TRANSPORTS,
                    selectedTransport,
                    val -> {
                        selectedTransport = val;
                        transportSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessTransport), formatTransport(selectedTransport), true);
                        updateDynamicVisibility();
                        onValidityChanged.run();
                    }
            ));
            addView(transportSelectorCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            securitySelectorCell = createSelectorCell(context, LocaleController.getString(R.string.VlessSecurity), formatSecurity(selectedSecurity));
            securitySelectorCell.setOnClickListener(v -> cycleOrPickOption(
                    LocaleController.getString(R.string.VlessSecurity),
                    new String[]{"TLS", "REALITY"},
                    SECURITIES,
                    selectedSecurity,
                    val -> {
                        selectedSecurity = val;
                        securitySelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessSecurity), formatSecurity(selectedSecurity), true);
                        updateDynamicVisibility();
                        onValidityChanged.run();
                    }
            ));
            addView(securitySelectorCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            flowSelectorCell = createSelectorCell(context, LocaleController.getString(R.string.VlessFlow), formatFlow(selectedFlow));
            flowSelectorCell.setOnClickListener(v -> cycleOrPickOption(
                    LocaleController.getString(R.string.VlessFlow),
                    new String[]{LocaleController.getString(R.string.VlessFlowNone), "xtls-rprx-vision"},
                    FLOWS,
                    selectedFlow,
                    val -> {
                        selectedFlow = val;
                        flowSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessFlow), formatFlow(selectedFlow), true);
                        onValidityChanged.run();
                    }
            ));
            addView(flowSelectorCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            modeSelectorCell = createSelectorCell(context, LocaleController.getString(R.string.VlessXhttpMode), selectedMode);
            modeSelectorCell.setOnClickListener(v -> cycleOrPickOption(
                    LocaleController.getString(R.string.VlessXhttpMode),
                    XHTTP_MODES,
                    XHTTP_MODES,
                    selectedMode,
                    val -> {
                        selectedMode = val;
                        modeSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessXhttpMode), selectedMode, true);
                        onValidityChanged.run();
                    }
            ));
            addView(modeSelectorCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

            xhttpHostContainer = new OutlineTextContainerView(context);
            xhttpHostField = createEditField(context, xhttpHostContainer, LocaleController.getString(R.string.VlessXhttpHost), false);
            addFieldView(xhttpHostContainer, 12);

            xhttpPathContainer = new OutlineTextContainerView(context);
            xhttpPathField = createEditField(context, xhttpPathContainer, LocaleController.getString(R.string.VlessXhttpPath), false);
            addFieldView(xhttpPathContainer, 12);

            xhttpExtraContainer = new OutlineTextContainerView(context);
            xhttpExtraField = createEditField(context, xhttpExtraContainer, LocaleController.getString(R.string.VlessXhttpExtra), false);
            addFieldView(xhttpExtraContainer, 12);

            sniContainer = new OutlineTextContainerView(context);
            sniField = createEditField(context, sniContainer, LocaleController.getString(R.string.VlessSni), false);
            addFieldView(sniContainer, 12);

            fpSelectorCell = createSelectorCell(context, LocaleController.getString(R.string.VlessFingerprintPreset), "chrome");
            fpSelectorCell.setOnClickListener(v -> cycleOrPickOption(
                    LocaleController.getString(R.string.VlessFingerprintPreset),
                    new String[]{"chrome", "firefox", "safari", "ios", "android", "edge", "random", "randomized", LocaleController.getString(R.string.VlessFingerprintNone)},
                    FINGERPRINTS,
                    fpCustomField.getText().toString().trim(),
                    val -> {
                        fpCustomField.setText(val);
                        fpSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessFingerprintPreset), TextUtils.isEmpty(val) ? LocaleController.getString(R.string.VlessFingerprintNone) : val, true);
                        onValidityChanged.run();
                    }
            ));
            addView(fpSelectorCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

            fpCustomContainer = new OutlineTextContainerView(context);
            fpCustomField = createEditField(context, fpCustomContainer, LocaleController.getString(R.string.VlessFingerprint), false);
            addFieldView(fpCustomContainer, 12);

            alpnContainer = new OutlineTextContainerView(context);
            alpnField = createEditField(context, alpnContainer, LocaleController.getString(R.string.VlessAlpn), false);
            addFieldView(alpnContainer, 12);

            pcsContainer = new OutlineTextContainerView(context);
            pcsField = createEditField(context, pcsContainer, LocaleController.getString(R.string.VlessPinnedCert), false);
            addFieldView(pcsContainer, 12);

            vcnContainer = new OutlineTextContainerView(context);
            vcnField = createEditField(context, vcnContainer, LocaleController.getString(R.string.VlessVerifyCertName), false);
            addFieldView(vcnContainer, 12);

            pbkContainer = new OutlineTextContainerView(context);
            pbkField = createEditField(context, pbkContainer, LocaleController.getString(R.string.VlessRealityPbk), true);
            addFieldView(pbkContainer, 12);

            sidContainer = new OutlineTextContainerView(context);
            sidField = createEditField(context, sidContainer, LocaleController.getString(R.string.VlessRealitySid), false);
            addFieldView(sidContainer, 12);

            spxContainer = new OutlineTextContainerView(context);
            spxField = createEditField(context, spxContainer, LocaleController.getString(R.string.VlessRealitySpx), false);
            addFieldView(spxContainer, 12);

            fragModeSelectorCell = createSelectorCell(context, LocaleController.getString(R.string.VlessFragMode), formatFragMode(selectedFragMode));
            fragModeSelectorCell.setOnClickListener(v -> cycleOrPickOption(
                    LocaleController.getString(R.string.VlessFragMode),
                    new String[]{
                            LocaleController.getString(R.string.VlessFragModeOff),
                            LocaleController.getString(R.string.VlessFragModeFragment),
                            LocaleController.getString(R.string.VlessFragModeCustom)
                    },
                    new String[]{VlessProfile.FRAG_MODE_OFF, VlessProfile.FRAG_MODE_FRAGMENT, VlessProfile.FRAG_MODE_CUSTOM},
                    selectedFragMode,
                    val -> {
                        selectedFragMode = val;
                        fragModeSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessFragMode), formatFragMode(val), true);
                        if (VlessProfile.FRAG_MODE_FRAGMENT.equals(val)
                                && TextUtils.isEmpty(fragPacketsField.getText())
                                && TextUtils.isEmpty(fragLengthField.getText())
                                && TextUtils.isEmpty(fragDelayField.getText())
                                && TextUtils.isEmpty(fragMaxSplitField.getText())) {
                            suppressUpdates = true;
                            try {
                                fragPacketsField.setText("tlshello");
                                fragLengthField.setText("6-12");
                                fragDelayField.setText("0");
                                fragMaxSplitField.setText("6-12");
                                syncContainerVisuals();
                            } finally {
                                suppressUpdates = false;
                            }
                        } else if (VlessProfile.FRAG_MODE_CUSTOM.equals(val) && TextUtils.isEmpty(fmRawField.getText())) {
                            String p = fragPacketsField.getText().toString().trim();
                            String l = fragLengthField.getText().toString().trim();
                            String d = fragDelayField.getText().toString().trim();
                            String m = fragMaxSplitField.getText().toString().trim();
                            if (!TextUtils.isEmpty(p) || !TextUtils.isEmpty(l) || !TextUtils.isEmpty(d) || !TextUtils.isEmpty(m)) {
                                VlessProfile tmp = VlessProfile.createDefault();
                                tmp.setFragmentConfig(p, l, d, m);
                                suppressUpdates = true;
                                try {
                                    fmRawField.setText(tmp.getFmJson());
                                    syncContainerVisuals();
                                } finally {
                                    suppressUpdates = false;
                                }
                            }
                        }
                        updateDynamicVisibility();
                        onValidityChanged.run();
                    }
            ));
            addView(fragModeSelectorCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

            fragPacketsContainer = new OutlineTextContainerView(context);
            fragPacketsField = createEditField(context, fragPacketsContainer, LocaleController.getString(R.string.VlessFragPackets), false);
            addFieldView(fragPacketsContainer, 12);

            fragLengthContainer = new OutlineTextContainerView(context);
            fragLengthField = createEditField(context, fragLengthContainer, LocaleController.getString(R.string.VlessFragLength), false);
            addFieldView(fragLengthContainer, 12);

            fragDelayContainer = new OutlineTextContainerView(context);
            fragDelayField = createEditField(context, fragDelayContainer, LocaleController.getString(R.string.VlessFragDelay), false);
            addFieldView(fragDelayContainer, 12);

            fragMaxSplitContainer = new OutlineTextContainerView(context);
            fragMaxSplitField = createEditField(context, fragMaxSplitContainer, LocaleController.getString(R.string.VlessFragMaxSplit), false);
            addFieldView(fragMaxSplitContainer, 12);

            fmRawContainer = new OutlineTextContainerView(context);
            fmRawField = createEditField(context, fmRawContainer, LocaleController.getString(R.string.VlessFmRaw), false);
            addFieldView(fmRawContainer, 12);

            warningView = new TextView(context);
            warningView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            ThemeBind.textColor(warningView, Theme.key_windowBackgroundWhiteGrayText4);
            warningView.setVisibility(GONE);
            addView(warningView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 0, 4, 8));

            errorView = new TextView(context);
            errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            ThemeBind.textColor(errorView, Theme.key_text_RedRegular);
            errorView.setVisibility(GONE);
            addView(errorView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 0, 4, 10));

            testConnectionCell = createActionCell(context, LocaleController.getString(R.string.VlessTestThreeStage), true);
            addView(testConnectionCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            diagnosticsCell = createActionCell(context, LocaleController.getString(R.string.VlessDiagnosticsAndStats), false);
            diagnosticsCell.setOnClickListener(v -> showDiagnosticsDialog(fragment.getParentActivity()));
            addView(diagnosticsCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            scopeNoticeCell = new TextInfoPrivacyCell(context);
            scopeNoticeCell.setText(LocaleController.getString(R.string.VlessStrictAndScopeNotice));
            addView(scopeNoticeCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            updateDynamicVisibility();
            } finally {
                suppressUpdates = false;
            }
        }

        public void bindTestAction(@NonNull OnClickListener listener) {
            testConnectionCell.setOnClickListener(listener);
        }

        public void loadFromProfile(VlessProfile profile) {
            if (profile == null) {
                profile = VlessProfile.createDefault();
            }
            backingProfile = profile;
            suppressUpdates = true;
            try {
                uuidField.setText(profile.getUuid());
                encryptionField.setText(profile.getEncryption());
                selectedTransport = "xhttp".equalsIgnoreCase(profile.getNetwork()) ? "xhttp" : "raw";
                selectedSecurity = "reality".equalsIgnoreCase(profile.getSecurity()) ? "reality" : "tls";
                selectedFlow = profile.getFlow();
                selectedMode = TextUtils.isEmpty(profile.getMode()) ? "auto" : profile.getMode();

                transportSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessTransport), formatTransport(selectedTransport), true);
                securitySelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessSecurity), formatSecurity(selectedSecurity), true);
                flowSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessFlow), formatFlow(selectedFlow), true);
                modeSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessXhttpMode), selectedMode, true);

                xhttpHostField.setText(profile.getHost());
                xhttpPathField.setText(profile.getPath());
                xhttpExtraField.setText(profile.getExtraJson());
                sniField.setText(profile.getSni());
                String fp = profile.getFp();
                fpCustomField.setText(fp);
                fpSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessFingerprintPreset), TextUtils.isEmpty(fp) ? LocaleController.getString(R.string.VlessFingerprintNone) : fp, true);
                alpnField.setText(profile.getAlpnCsv());
                pcsField.setText(profile.rootOpt("pcs"));
                vcnField.setText(profile.rootOpt("vcn"));
                pbkField.setText(profile.getPbk());
                sidField.setText(profile.getSid());
                spxField.setText(profile.getSpx());

                selectedFragMode = profile.getFragmentMode();
                fragModeSelectorCell.setTextAndValue(LocaleController.getString(R.string.VlessFragMode), formatFragMode(selectedFragMode), true);
                fragPacketsField.setText(profile.getFragmentPackets());
                fragLengthField.setText(profile.getFragmentLength());
                fragDelayField.setText(profile.getFragmentDelay());
                fragMaxSplitField.setText(profile.getFragmentMaxSplit());
                fmRawField.setText(profile.getFmJson());

                syncContainerVisuals();
                updateDynamicVisibility();
                showWarnings(profile.getWarnings());
                setValidationError(null);
            } finally {
                suppressUpdates = false;
            }
        }

        public String buildValidatedConfig(String name, String address, int port, String[] outError) {
            if (backingProfile == null) {
                backingProfile = VlessProfile.createDefault();
            }
            backingProfile.setName(name);
            backingProfile.setAddress(address != null ? address.trim() : "");
            backingProfile.setPort(port);
            backingProfile.setUuid(uuidField.getText().toString().trim());
            backingProfile.setEncryption(encryptionField.getText().toString().trim());
            backingProfile.setNetwork(selectedTransport);
            backingProfile.setSecurity(selectedSecurity);
            backingProfile.setFlow("raw".equals(selectedTransport) ? selectedFlow : "");

            if ("xhttp".equals(selectedTransport)) {
                backingProfile.setMode(selectedMode);
                backingProfile.setHost(xhttpHostField.getText().toString().trim());
                backingProfile.setPath(xhttpPathField.getText().toString().trim());
                String rawExtra = xhttpExtraField.getText().toString().trim();
                if (!backingProfile.setExtraJson(rawExtra)) {
                    String err = LocaleController.getString(R.string.VlessErrInvalidExtraJson);
                    setValidationError(err);
                    if (outError != null && outError.length > 0) outError[0] = err;
                    return "";
                }
            } else {
                backingProfile.setMode("");
                backingProfile.setHost("");
                backingProfile.setPath("");
                backingProfile.setExtraJson("");
            }

            backingProfile.setSni(sniField.getText().toString().trim());
            backingProfile.setFp(fpCustomField.getText().toString().trim());

            if ("tls".equals(selectedSecurity)) {
                backingProfile.setAlpnCsv(alpnField.getText().toString().trim());
                backingProfile.putOpt("pcs", pcsField.getText().toString().trim());
                backingProfile.putOpt("vcn", vcnField.getText().toString().trim());
                backingProfile.setPbk("");
                backingProfile.setSid("");
                backingProfile.setSpx("");
            } else {
                backingProfile.setAlpnCsv("");
                backingProfile.putOpt("pcs", "");
                backingProfile.putOpt("vcn", "");
                backingProfile.setPbk(pbkField.getText().toString().trim());
                backingProfile.setSid(sidField.getText().toString().trim());
                backingProfile.setSpx(spxField.getText().toString().trim());
            }

            if (VlessProfile.FRAG_MODE_FRAGMENT.equals(selectedFragMode)) {
                backingProfile.setFragmentConfig(
                        fragPacketsField.getText().toString().trim(),
                        fragLengthField.getText().toString().trim(),
                        fragDelayField.getText().toString().trim(),
                        fragMaxSplitField.getText().toString().trim()
                );
            } else if (VlessProfile.FRAG_MODE_CUSTOM.equals(selectedFragMode)) {
                String rawFm = fmRawField.getText().toString().trim();
                if (!backingProfile.setFmJson(rawFm)) {
                    String err = LocaleController.getString(R.string.VlessErrInvalidFmJson);
                    setValidationError(err);
                    if (outError != null && outError.length > 0) outError[0] = err;
                    return "";
                }
            } else {
                backingProfile.setFmJson("");
            }

            String[] res = ConnectionsManager.vlessValidateConfig(backingProfile.toJsonString());
            String normalized = res != null && res.length > 0 ? res[0] : "";
            String err = res != null && res.length > 1 ? res[1] : "";
            if (!TextUtils.isEmpty(err) || TextUtils.isEmpty(normalized)) {
                setValidationError(err);
                if (outError != null && outError.length > 0) outError[0] = err;
                return "";
            }
            VlessProfile validated = VlessProfile.fromJson(normalized);
            backingProfile = validated;
            showWarnings(validated.getWarnings());
            setValidationError(null);
            if (outError != null && outError.length > 0) outError[0] = "";
            return normalized;
        }

        public boolean isQuickLocallyValid(String address, int port) {
            if (TextUtils.isEmpty(address) || TextUtils.isEmpty(address.trim()) || port <= 0 || port > 65535) {
                return false;
            }
            if (TextUtils.isEmpty(uuidField.getText().toString().trim())) {
                return false;
            }
            if ("reality".equals(selectedSecurity) && TextUtils.isEmpty(pbkField.getText().toString().trim())) {
                return false;
            }
            return true;
        }

        public void setValidationError(String err) {
            if (errorView == null) {
                return;
            }
            if (TextUtils.isEmpty(err)) {
                errorView.setVisibility(GONE);
                errorView.setText("");
            } else {
                errorView.setVisibility(VISIBLE);
                errorView.setText(err);
            }
        }

        private void showWarnings(List<String> warnings) {
            if (warningView == null) {
                return;
            }
            if (warnings == null || warnings.isEmpty()) {
                warningView.setVisibility(GONE);
                warningView.setText("");
            } else {
                warningView.setVisibility(VISIBLE);
                warningView.setText(TextUtils.join("\n", warnings));
            }
        }

        private void updateDynamicVisibility() {
            boolean isXhttp = "xhttp".equals(selectedTransport);
            boolean isReality = "reality".equals(selectedSecurity);

            flowSelectorCell.setVisibility(isXhttp ? GONE : VISIBLE);
            modeSelectorCell.setVisibility(isXhttp ? VISIBLE : GONE);
            xhttpHostContainer.setVisibility(isXhttp ? VISIBLE : GONE);
            xhttpPathContainer.setVisibility(isXhttp ? VISIBLE : GONE);
            xhttpExtraContainer.setVisibility(isXhttp ? VISIBLE : GONE);

            alpnContainer.setVisibility(isReality ? GONE : VISIBLE);
            pcsContainer.setVisibility(isReality ? GONE : VISIBLE);
            vcnContainer.setVisibility(isReality ? GONE : VISIBLE);

            pbkContainer.setVisibility(isReality ? VISIBLE : GONE);
            sidContainer.setVisibility(isReality ? VISIBLE : GONE);
            spxContainer.setVisibility(isReality ? VISIBLE : GONE);

            boolean isFragStructured = VlessProfile.FRAG_MODE_FRAGMENT.equals(selectedFragMode);
            boolean isFragCustom = VlessProfile.FRAG_MODE_CUSTOM.equals(selectedFragMode);
            fragPacketsContainer.setVisibility(isFragStructured ? VISIBLE : GONE);
            fragLengthContainer.setVisibility(isFragStructured ? VISIBLE : GONE);
            fragDelayContainer.setVisibility(isFragStructured ? VISIBLE : GONE);
            fragMaxSplitContainer.setVisibility(isFragStructured ? VISIBLE : GONE);
            fmRawContainer.setVisibility(isFragCustom ? VISIBLE : GONE);
        }

        private void handleClipboardPaste() {
            Context ctx = getContext();
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            String clipText = "";
            if (cm != null) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0) != null) {
                    CharSequence cs = clip.getItemAt(0).coerceToText(ctx);
                    clipText = cs != null ? cs.toString().trim() : "";
                }
            }
            if (TextUtils.isEmpty(clipText)) {
                Toast.makeText(ctx, LocaleController.getString(R.string.VlessClipboardEmpty), Toast.LENGTH_SHORT).show();
                return;
            }
            String[] lines = clipText.split("[\\r\\n]+");
            if (lines.length > 1 && !clipText.startsWith("{")) {
                ProxyController.BatchImportResult batch = ProxyController.getInstance().importVlessBatch(clipText);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
                String msg = LocaleController.formatString(R.string.VlessBatchResult, batch.imported, batch.failed);
                BulletinFactory.of(fragment).createSuccessBulletin(msg).show();
                if (!batch.proxies.isEmpty()) {
                    VlessProfile first = VlessProfile.fromJson(batch.proxies.get(0).settings.getVlessConfig());
                    onImportedFromExternal.onImported(first);
                }
                return;
            }
            applyRawConfigInput(clipText);
        }

        private void applyRawConfigInput(String rawInput) {
            String[] err = new String[1];
            ProxySettings settings = ProxySettings.fromVlessInput(rawInput, err);
            if (settings == null || !settings.isValid()) {
                setValidationError(!TextUtils.isEmpty(err[0]) ? err[0] : "Invalid VLESS input");
                return;
            }
            VlessProfile prof = VlessProfile.fromJson(settings.getVlessConfig());
            loadFromProfile(prof);
            onImportedFromExternal.onImported(prof);
        }

        private void showSingleImportDialog() {
            Context ctx = fragment.getParentActivity();
            if (ctx == null) return;
            EditTextBoldCursor edit = new EditTextBoldCursor(ctx);
            edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            ThemeBind.textColor(edit, Theme.key_dialogTextBlack);
            edit.setHint("vless://... or {\"outbounds\":[...]}");
            edit.setSingleLine(false);
            edit.setMaxLines(8);
            FrameLayout container = new FrameLayout(ctx);
            container.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(8), AndroidUtilities.dp(20), AndroidUtilities.dp(4));
            container.addView(edit, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            new AlertDialog.Builder(ctx)
                    .setTitle(LocaleController.getString(R.string.VlessImportJson))
                    .setView(container)
                    .setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> applyRawConfigInput(edit.getText().toString()))
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                    .show();
        }

        private void launchQrScanner() {
            CameraScanActivity.showAsSheet(fragment, true, CameraScanActivity.TYPE_QR, new CameraScanActivity.CameraScanActivityDelegate() {
                @Override
                public void didFindQr(String text) {
                    AndroidUtilities.runOnUIThread(() -> applyRawConfigInput(text));
                }
            });
        }

        private EditTextBoldCursor createEditField(Context ctx, OutlineTextContainerView container, String label, boolean secretMask) {
            container.setText(label);
            EditTextBoldCursor edit = new EditTextBoldCursor(ctx);
            edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            ThemeBind.editHintColor(edit, Theme.key_windowBackgroundWhiteHintText);
            ThemeBind.textColor(edit, Theme.key_windowBackgroundWhiteBlackText);
            edit.setBackground(null);
            ThemeBind.cursorColor(edit, Theme.key_windowBackgroundWhiteBlackText);
            edit.setCursorSize(AndroidUtilities.dp(18));
            edit.setCursorWidth(1.5f);
            edit.setSingleLine(true);
            edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            if (secretMask) {
                edit.setTransformationMethod(PasswordTransformationMethod.getInstance());
                edit.setOnFocusChangeListener((v, hasFocus) -> {
                    int sel = Math.max(0, edit.getSelectionStart());
                    edit.setTransformationMethod(hasFocus ? null : PasswordTransformationMethod.getInstance());
                    edit.setSelection(Math.min(sel, edit.length()));
                    animateContainer(container, edit, hasFocus, true);
                });
            } else {
                edit.setOnFocusChangeListener((v, hasFocus) -> animateContainer(container, edit, hasFocus, true));
            }
            edit.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(Editable s) {
                    animateContainer(container, edit, edit.hasFocus(), true);
                    if (!suppressUpdates) {
                        setValidationError(null);
                        onValidityChanged.run();
                    }
                }
            });
            edit.setPadding(0, AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14));
            container.addView(edit, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 16, 0, 16, 0));
            container.attachEditText(edit);
            animateContainer(container, edit, false, false);
            return edit;
        }

        private void addFieldView(OutlineTextContainerView container, int bottomDp) {
            addView(container, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, bottomDp));
        }

        private void syncContainerVisuals() {
            animateContainer(uuidContainer, uuidField, uuidField.hasFocus(), false);
            animateContainer(encryptionContainer, encryptionField, encryptionField.hasFocus(), false);
            animateContainer(xhttpHostContainer, xhttpHostField, xhttpHostField.hasFocus(), false);
            animateContainer(xhttpPathContainer, xhttpPathField, xhttpPathField.hasFocus(), false);
            animateContainer(xhttpExtraContainer, xhttpExtraField, xhttpExtraField.hasFocus(), false);
            animateContainer(sniContainer, sniField, sniField.hasFocus(), false);
            animateContainer(fpCustomContainer, fpCustomField, fpCustomField.hasFocus(), false);
            animateContainer(alpnContainer, alpnField, alpnField.hasFocus(), false);
            animateContainer(pcsContainer, pcsField, pcsField.hasFocus(), false);
            animateContainer(vcnContainer, vcnField, vcnField.hasFocus(), false);
            animateContainer(pbkContainer, pbkField, pbkField.hasFocus(), false);
            animateContainer(sidContainer, sidField, sidField.hasFocus(), false);
            animateContainer(spxContainer, spxField, spxField.hasFocus(), false);
            animateContainer(fragPacketsContainer, fragPacketsField, fragPacketsField.hasFocus(), false);
            animateContainer(fragLengthContainer, fragLengthField, fragLengthField.hasFocus(), false);
            animateContainer(fragDelayContainer, fragDelayField, fragDelayField.hasFocus(), false);
            animateContainer(fragMaxSplitContainer, fragMaxSplitField, fragMaxSplitField.hasFocus(), false);
            animateContainer(fmRawContainer, fmRawField, fmRawField.hasFocus(), false);
        }

        private static void animateContainer(OutlineTextContainerView c, EditTextBoldCursor e, boolean focused, boolean animated) {
            boolean hasText = e.getText() != null && e.length() > 0;
            c.animateSelection(focused ? 1f : 0f, (focused || hasText) ? 1f : 0f, animated);
        }

        private TextSettingsCell createActionCell(Context ctx, String text, boolean divider) {
            TextSettingsCell cell = new TextSettingsCell(ctx);
            ThemeBind.selectorBackground(cell, Theme.getSelectorDrawable(true), ThemeBind.of(Theme.key_windowBackgroundWhite), ThemeBind.of(Theme.key_listSelector));
            ThemeBind.textColor(cell.getTextView(), Theme.key_windowBackgroundWhiteBlueText4);
            cell.setText(text, divider);
            return cell;
        }

        private TextSettingsCell createSelectorCell(Context ctx, String title, String value) {
            TextSettingsCell cell = new TextSettingsCell(ctx);
            ThemeBind.selectorBackground(cell, Theme.getSelectorDrawable(true), ThemeBind.of(Theme.key_windowBackgroundWhite), ThemeBind.of(Theme.key_listSelector));
            cell.setTextAndValue(title, value, true);
            return cell;
        }

        private interface ValuePick {
            void onPicked(String value);
        }

        private void cycleOrPickOption(String title, String[] labels, String[] values, String currentValue, ValuePick callback) {
            Context ctx = fragment.getParentActivity();
            if (ctx == null) return;
            new AlertDialog.Builder(ctx)
                    .setTitle(title)
                    .setItems(labels, (d, which) -> callback.onPicked(values[which]))
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                    .show();
        }

        private static String formatTransport(String raw) {
            return "xhttp".equalsIgnoreCase(raw) ? "XHTTP" : "TCP / RAW";
        }

        private static String formatSecurity(String raw) {
            return "reality".equalsIgnoreCase(raw) ? "REALITY" : "TLS";
        }

        private static String formatFlow(String raw) {
            return TextUtils.isEmpty(raw) ? LocaleController.getString(R.string.VlessFlowNone) : raw;
        }

        private static String formatFragMode(String mode) {
            if (VlessProfile.FRAG_MODE_FRAGMENT.equals(mode)) {
                return LocaleController.getString(R.string.VlessFragModeFragment);
            }
            if (VlessProfile.FRAG_MODE_CUSTOM.equals(mode)) {
                return LocaleController.getString(R.string.VlessFragModeCustom);
            }
            return LocaleController.getString(R.string.VlessFragModeOff);
        }
    }

    public static void showBatchImportDialog(BaseFragment fragment, Runnable onImported) {
        if (fragment == null || fragment.getParentActivity() == null) return;
        Context ctx = fragment.getParentActivity();
        EditTextBoldCursor edit = new EditTextBoldCursor(ctx);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        ThemeBind.textColor(edit, Theme.key_dialogTextBlack);
        edit.setHint(LocaleController.getString(R.string.VlessBatchImportHint));
        edit.setSingleLine(false);
        edit.setMaxLines(12);

        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence clip = cm.getPrimaryClip().getItemAt(0).coerceToText(ctx);
            if (clip != null && (clip.toString().contains("vless://") || clip.toString().trim().startsWith("{"))) {
                edit.setText(clip.toString());
            }
        }

        FrameLayout box = new FrameLayout(ctx);
        box.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(8), AndroidUtilities.dp(20), AndroidUtilities.dp(4));
        box.addView(edit, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        new AlertDialog.Builder(ctx)
                .setTitle(LocaleController.getString(R.string.VlessBatchImport))
                .setView(box)
                .setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
                    String text = edit.getText().toString();
                    Utilities.globalQueue.postRunnable(() -> {
                        ProxyController.BatchImportResult res = ProxyController.getInstance().importVlessBatch(text);
                        AndroidUtilities.runOnUIThread(() -> {
                            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
                            String msg = LocaleController.formatString(R.string.VlessBatchResult, res.imported, res.failed);
                            if (res.imported > 0) {
                                BulletinFactory.of(fragment).createSuccessBulletin(msg).show();
                            } else {
                                BulletinFactory.of(fragment).createErrorBulletin(msg + (res.errors.isEmpty() ? "" : (": " + res.errors.get(0)))).show();
                            }
                            if (onImported != null) {
                                onImported.run();
                            }
                        });
                    });
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .show();
    }

    public static void showProbeDialog(Context ctx, String vlessConfigJson) {
        if (ctx == null || TextUtils.isEmpty(vlessConfigJson)) return;
        AlertDialog progress = new AlertDialog(ctx, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        progress.show();
        Utilities.globalQueue.postRunnable(() -> {
            String report = ConnectionsManager.vlessProbe(vlessConfigJson, "149.154.167.50", 443, 8000);
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    progress.dismiss();
                } catch (Throwable ignored) {
                }
                String formatted = formatProbeReport(report);
                new AlertDialog.Builder(ctx)
                        .setTitle(LocaleController.getString(R.string.VlessTestThreeStage))
                        .setMessage(formatted)
                        .setPositiveButton(LocaleController.getString(R.string.OK), null)
                        .show();
            });
        });
    }

    public static void showDiagnosticsDialog(Context ctx) {
        if (ctx == null) return;
        String version = ConnectionsManager.vlessGetVersion();
        String stats = ConnectionsManager.vlessGetStats();
        String logs = ConnectionsManager.vlessGetLogs();
        boolean strict = ProxySettings.isVlessStrictMode();

        StringBuilder sb = new StringBuilder();
        sb.append("Core: ").append(TextUtils.isEmpty(version) ? "unloaded" : version).append('\n');
        sb.append("Strict mode (no fallback): ").append(strict ? "ON" : "OFF").append('\n');
        if (!TextUtils.isEmpty(stats)) {
            try {
                JSONObject st = new JSONObject(stats);
                sb.append("Active conns: ").append(st.optLong("activeConns"))
                        .append(" | Total dials: ").append(st.optLong("totalDials"))
                        .append(" (failed: ").append(st.optLong("failedDials")).append(")\n");
                sb.append("RX: ").append(AndroidUtilities.formatFileSize(st.optLong("rxBytes")))
                        .append(" | TX: ").append(AndroidUtilities.formatFileSize(st.optLong("txBytes"))).append("\n");
            } catch (Exception e) {
                sb.append("Stats: ").append(stats).append('\n');
            }
        }
        sb.append("\n").append(LocaleController.getString(R.string.VlessStrictAndScopeNotice)).append("\n\n");
        sb.append("--- Redacted Diagnostic Log ---\n");
        sb.append(TextUtils.isEmpty(logs) ? "(empty)" : logs);

        String report = sb.toString();
        TextView tv = new TextView(ctx);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        ThemeBind.textColor(tv, Theme.key_dialogTextBlack);
        tv.setText(report);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(ctx);
        sv.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(8));
        sv.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(ctx)
                .setTitle(LocaleController.getString(R.string.VlessDiagnosticsAndStats))
                .setView(sv)
                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                .setNeutralButton(LocaleController.getString(R.string.Copy), (d, w) -> {
                    AndroidUtilities.addToClipboard(report);
                    Toast.makeText(ctx, LocaleController.getString(R.string.TextCopied), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static String formatProbeReport(String reportJson) {
        if (TextUtils.isEmpty(reportJson)) {
            return "Probe failed (empty response).";
        }
        try {
            JSONObject obj = new JSONObject(reportJson);
            StringBuilder sb = new StringBuilder();
            appendStage(sb, "1. TCP Connect", obj.optJSONObject("tcp"));
            appendStage(sb, "2. Xray Handshake", obj.optJSONObject("xrayHandshake"));
            appendStage(sb, "3. MTProto Probe", obj.optJSONObject("mtprotoProbe"));
            sb.append("\nTotal: ").append(obj.optLong("totalDurationMs")).append(" ms");
            String summary = obj.optString("error");
            if (!TextUtils.isEmpty(summary)) {
                sb.append("\nError: ").append(summary);
            }
            return sb.toString();
        } catch (Exception e) {
            return reportJson;
        }
    }

    private static void appendStage(StringBuilder sb, String title, JSONObject stage) {
        sb.append(title).append(": ");
        if (stage == null) {
            sb.append("not run\n");
            return;
        }
        boolean ok = stage.optBoolean("ok");
        sb.append(ok ? "OK" : "FAIL")
                .append(" (").append(stage.optLong("durationMs")).append(" ms)");
        String err = stage.optString("error");
        if (!TextUtils.isEmpty(err)) {
            sb.append(" — ").append(err);
        }
        sb.append('\n');
    }
}
