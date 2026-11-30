package app.zevlight;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import app.zevlight.CommandMatcher.Heard;

/**
 * The one screen: a big torch button, a Listen button, what was heard, and the voice settings.
 * The microphone is used only between tapping Listen and tapping Stop (or leaving the screen).
 * Nothing heard is saved; only the settings (phrases, secret word, language) are.
 */
public class MainActivity extends Activity implements Torch.Listener, RecognitionListener {
    private static final int REQ_MIC = 1;
    private static final long QUIET_LIMIT_MS = 5 * 60_000; // stop after 5 minutes without speech
    private static final String MALAYALAM = "ml-IN";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable restart = this::listenOnce;

    private SharedPreferences prefs;
    private Torch torch;
    private CommandMatcher matcher;
    private SpeechRecognizer recognizer;
    private boolean listening, resumed, micDenied, startAfterGrant, canListen;
    private long lastSpeechAt, roundStartedAt;
    private int retries, fastFails;
    private String message; // last problem to show, or null

    private BulbButton bulb;
    private TextView stateView, exampleView, problemView, heardView, resultView, secretNote;
    private Button listenButton, settingsButton, englishChip, malayalamChip;
    private EditText onField, offField, secretField;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        torch = new Torch(this, this);
        setContentView(build());
        rebuildMatcher();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        canListen = SpeechRecognizer.isRecognitionAvailable(this); // a recogniser may have been installed meanwhile
        if (hasMic()) micDenied = false;
        torch.start();
        render();
        if (startAfterGrant) { // the permission dialog paused the screen
            startAfterGrant = false;
            if (hasMic()) startListening();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (listening) stopListening(null); // never listen in the background
        torch.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (recognizer != null) recognizer.destroy();
        super.onDestroy();
    }

    // ---- layout ----

    private View build() {
        LinearLayout col = Ui.cappedColumn(this, 600);
        int side = Ui.dp(this, 16);
        col.setPadding(side, Ui.dp(this, 12), side, Ui.dp(this, 32));

        TextView title = Ui.text(this, 34, R.color.text);
        title.setTypeface(Ui.HEAVY);
        title.setText("Zev Light");
        Ui.heading(title);
        col.addView(title, Ui.matchWidth(this, 8));
        TextView sub = Ui.text(this, 15, R.color.muted);
        sub.setText("A voice switch for your phone's torch");
        col.addView(sub, Ui.matchWidth(this, 2));

        bulb = new BulbButton(this);
        bulb.setOnClickListener(v -> toggleTorch());
        col.addView(bulb, Ui.matchWidth(this, 12));

        stateView = Ui.text(this, 20, R.color.text);
        stateView.setTypeface(Ui.MEDIUM);
        stateView.setGravity(Gravity.CENTER_HORIZONTAL);
        stateView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // the bulb says on/off
        col.addView(stateView, Ui.matchWidth(this, 4));

        listenButton = Ui.pill(this);
        listenButton.setOnClickListener(v -> { if (listening) stopListening(null); else startListening(); });
        col.addView(listenButton, Ui.matchWidth(this, 20));

        exampleView = Ui.text(this, 15, R.color.muted);
        exampleView.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(exampleView, Ui.matchWidth(this, 8));

        problemView = Ui.text(this, 15, R.color.warn);
        problemView.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        col.addView(problemView, Ui.matchWidth(this, 12));
        settingsButton = Ui.rowButton(this, "Open app settings");
        settingsButton.setOnClickListener(v -> openAppSettings());
        col.addView(settingsButton, Ui.matchWidth(this, 0));

        // What was heard.
        col.addView(Ui.sectionHeader(this, "Heard"), Ui.matchWidth(this, 24));
        LinearLayout heardCard = Ui.card(this);
        heardCard.setPadding(side, Ui.dp(this, 12), side, Ui.dp(this, 14));
        heardView = Ui.text(this, 22, R.color.text);
        heardCard.addView(heardView);
        resultView = Ui.text(this, 15, R.color.muted);
        resultView.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        heardCard.addView(resultView, Ui.matchWidth(this, 4));
        col.addView(heardCard, Ui.matchWidth(this, 8));

        // Settings.
        col.addView(Ui.sectionHeader(this, "Voice commands"), Ui.matchWidth(this, 24));
        LinearLayout card = Ui.card(this);
        onField = Ui.field(this, card, "Turn on with", CommandMatcher.DEFAULT_ON);
        Ui.separator(this, card, 16);
        offField = Ui.field(this, card, "Turn off with", CommandMatcher.DEFAULT_OFF);
        Ui.separator(this, card, 16);
        secretField = Ui.field(this, card, "Secret word (optional, say it first)", "none");
        secretNote = Ui.text(this, 13, R.color.muted);
        secretNote.setPaddingRelative(side, 0, side, Ui.dp(this, 12));
        card.addView(secretNote);
        Ui.separator(this, card, 16);

        TextView langLabel = Ui.text(this, 13, R.color.muted);
        langLabel.setText("Language you speak");
        langLabel.setPaddingRelative(side, Ui.dp(this, 12), side, 0);
        card.addView(langLabel);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 14));
        englishChip = chip("English", false);
        malayalamChip = chip("മലയാളം", true);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        chips.addView(englishChip, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        half2.setMarginStart(Ui.dp(this, 8));
        chips.addView(malayalamChip, half2);
        card.addView(chips);
        col.addView(card, Ui.matchWidth(this, 8));

        TextView foot = Ui.text(this, 13, R.color.muted);
        foot.setText("Separate phrases with commas. Your phone's speech recognition service (often Google's) "
                + "turns speech into text. Zev Light asks it to work offline, but it may still send audio to its "
                + "servers, for example without the offline language pack. Zev Light itself has no internet "
                + "permission and keeps nothing it hears.");
        foot.setPaddingRelative(side, 0, side, 0);
        col.addView(foot, Ui.matchWidth(this, 8));

        onField.setText(prefs.getString("on", ""));
        offField.setText(prefs.getString("off", ""));
        secretField.setText(prefs.getString("secret", ""));
        watch(onField, "on");
        watch(offField, "off");
        watch(secretField, "secret");

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col, Ui.centredTop());
        Ui.edgeToEdge(this, scroll);
        return scroll;
    }

    private Button chip(String label, boolean malayalam) {
        Button b = Ui.pill(this);
        b.setText(label);
        b.setTextSize(17);
        b.setMinHeight(Ui.dp(this, 48));
        b.setMinimumHeight(Ui.dp(this, 48));
        b.setOnClickListener(v -> {
            prefs.edit().putString("lang", malayalam ? MALAYALAM : "").apply();
            if (listening) { // start again in the new language
                if (recognizer != null) recognizer.cancel();
                handler.removeCallbacks(restart);
                listenOnce();
            }
            render();
        });
        return b;
    }

    private void watch(EditText field, String key) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                prefs.edit().putString(key, s.toString()).apply();
                rebuildMatcher();
                render();
            }
        });
    }

    // ---- state ----

    private String onPhrases() { return orDefault(prefs.getString("on", ""), CommandMatcher.DEFAULT_ON); }
    private String offPhrases() { return orDefault(prefs.getString("off", ""), CommandMatcher.DEFAULT_OFF); }

    private static String orDefault(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private void rebuildMatcher() {
        matcher = new CommandMatcher(onPhrases(), offPhrases(), prefs.getString("secret", ""));
    }

    private boolean malayalam() { return MALAYALAM.equals(prefs.getString("lang", "")); }

    /** Recogniser language: Malayalam, or the phone's English variant (en-US if the phone is not in English). */
    private String languageTag() {
        if (malayalam()) return MALAYALAM;
        Locale l = Locale.getDefault();
        return "en".equals(l.getLanguage()) ? l.toLanguageTag() : "en-US";
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void torchChanged() { render(); }

    private void toggleTorch() {
        if (!torch.exists()) return;
        if (!torch.set(!torch.isOn())) message = "The torch is busy: another app is using the camera.";
        else message = null;
        bulb.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        render();
    }

    private void render() {
        if (bulb == null) return;
        boolean hasTorch = torch.exists();
        bulb.setOn(torch.isOn());
        bulb.setEnabled(hasTorch);
        bulb.setAlpha(hasTorch ? 1f : 0.4f);
        bulb.setListening(listening);
        bulb.setContentDescription(hasTorch ? "Torch" : "Torch (this phone has no flash)");
        stateView.setText(!hasTorch ? "No torch on this phone" : torch.isOn() ? "Light is on" : "Light is off");

        listenButton.setText(listening ? "Stop listening" : "Listen");
        Ui.stylePill(this, listenButton, !listening, R.color.card);
        listenButton.setEnabled(canListen);
        listenButton.setAlpha(canListen ? 1f : 0.4f);

        String on = CommandMatcher.firstPhrase(onPhrases()), off = CommandMatcher.firstPhrase(offPhrases());
        String secret = matcher.hasSecret() ? matcher.secretText() + " " : "";
        exampleView.setText(listening ? "Listening. Say “" + secret + on + "” or “" + secret + off + "”"
                : "Tap Listen, then say “" + secret + on + "”");
        secretNote.setText(matcher.hasSecret()
                ? "Commands must start with “" + matcher.secretText() + "”. The word alone does nothing."
                : "No secret word: anyone in the room can switch the light.");

        List<String> problems = new ArrayList<>();
        if (!hasTorch) problems.add("This phone has no flash, so there is no torch to switch. You can still try the voice commands.");
        else if (!torch.isAvailable()) problems.add("The torch is unavailable while another app uses the camera.");
        if (!canListen) problems.add("No speech recognition service on this phone. Install or switch on one "
                + "(for example Google's “Speech Recognition & Synthesis”), then come back.");
        if (micDenied) problems.add("Microphone permission is off. Zev Light uses the microphone only while Listen is on.");
        if (message != null) problems.add(message);
        problemView.setText(String.join("\n\n", problems));
        problemView.setVisibility(problems.isEmpty() ? View.GONE : View.VISIBLE);
        settingsButton.setVisibility(micDenied ? View.VISIBLE : View.GONE);

        if (heardView.getText().length() == 0) showIdleHeard();
        boolean ml = malayalam();
        styleChip(englishChip, !ml);
        styleChip(malayalamChip, ml);
    }

    private void styleChip(Button b, boolean selected) {
        Ui.stylePill(this, b, selected, R.color.field); // the chips sit on a card
        b.setSelected(selected);
        b.setContentDescription((b == malayalamChip ? "Malayalam" : "English") + (selected ? ", selected" : ""));
    }

    private void showIdleHeard() {
        heardView.setText("Nothing yet");
        heardView.setTextColor(Ui.color(this, R.color.muted));
        resultView.setText("Only what the phone hears while Listen is on shows here. Nothing is saved.");
    }

    // ---- listening ----

    private void startListening() {
        message = null;
        if (!hasMic()) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!canListen) { render(); return; }
        listening = true;
        retries = 0;
        fastFails = 0;
        lastSpeechAt = SystemClock.elapsedRealtime();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // leaving the screen stops listening
        listenOnce();
        render();
    }

    private void listenOnce() {
        if (!listening || !resumed) return;
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(this);
            }
            roundStartedAt = SystemClock.elapsedRealtime();
            recognizer.startListening(recognizerIntent());
        } catch (RuntimeException e) {
            stopListening("Could not start the speech recogniser.");
        }
    }

    private Intent recognizerIntent() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag());
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        return i;
    }

    private void stopListening(String why) {
        listening = false;
        handler.removeCallbacks(restart);
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        message = why;
        render();
    }

    private void restartSoon(long delayMs) {
        handler.removeCallbacks(restart);
        handler.postDelayed(restart, delayMs);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != REQ_MIC) return;
        micDenied = !hasMic();
        if (micDenied) render();
        else if (resumed) startListening();
        else startAfterGrant = true;
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            message = "Open Settings > Apps > Zev Light > Permissions and allow the microphone.";
            render();
        }
    }

    // ---- RecognitionListener ----

    @Override public void onReadyForSpeech(Bundle params) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int eventType, Bundle params) {}

    @Override public void onBeginningOfSpeech() {
        lastSpeechAt = SystemClock.elapsedRealtime();
        retries = 0;
        fastFails = 0;
    }

    @Override public void onRmsChanged(float rmsdB) {
        if (listening) bulb.setLevel(rmsdB);
    }

    @Override public void onPartialResults(Bundle partial) {
        if (!listening) return;
        ArrayList<String> list = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (list == null || list.isEmpty() || list.get(0) == null || list.get(0).trim().isEmpty()) return;
        heardView.setText("“" + list.get(0).trim() + "…”");
        heardView.setTextColor(Ui.color(this, R.color.muted));
    }

    @Override public void onResults(Bundle results) {
        if (!listening) return;
        retries = 0;
        Heard h = matcher.decide(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
        show(h);
        restartSoon(300);
    }

    private void show(Heard h) {
        String text = h.text.trim();
        if (text.isEmpty()) { // the recogniser returned nothing usable
            heardView.setText("Nothing recognised");
            heardView.setTextColor(Ui.color(this, R.color.muted));
            resultView.setText("Not a command.");
            resultView.setTextColor(Ui.color(this, R.color.muted));
            return;
        }
        heardView.setText("“" + text + "”");
        heardView.setTextColor(Ui.color(this, R.color.text));
        int colour = R.color.muted;
        String result;
        switch (h.outcome) {
            case ON:
            case OFF:
                boolean on = h.outcome == CommandMatcher.Outcome.ON;
                if (!torch.exists()) result = "Heard “light " + (on ? "on" : "off") + "”, but this phone has no torch.";
                else if (!torch.set(on)) result = "Could not switch the torch: another app is using the camera.";
                else {
                    result = on ? "Light on" : "Light off";
                    colour = R.color.yellow;
                    bulb.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                break;
            case NEEDS_SECRET: result = "Ignored: say the secret word first."; break;
            case BOTH: result = "Ignored: heard both on and off."; break;
            default: result = "Not a command."; break;
        }
        resultView.setText(result);
        resultView.setTextColor(Ui.color(this, colour));
        render();
    }

    @Override public void onError(int error) {
        if (!listening) return;
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                // A recogniser that gives up at once, round after round, would beep and spin forever.
                fastFails = SystemClock.elapsedRealtime() - roundStartedAt < 1500 ? fastFails + 1 : 0;
                if (fastFails >= 5) {
                    stopListening("The speech recogniser keeps stopping straight away. Check its offline language pack, then tap Listen again.");
                } else if (SystemClock.elapsedRealtime() - lastSpeechAt > QUIET_LIMIT_MS) {
                    stopListening("Stopped listening: nothing heard for 5 minutes.");
                } else {
                    restartSoon(300);
                }
                break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
            case SpeechRecognizer.ERROR_CLIENT:
            case SpeechRecognizer.ERROR_SERVER_DISCONNECTED:
                // Some recognisers need a fresh connection before the next round.
                if (++retries > 3) { stopListening("The speech recogniser is busy. Try again in a moment."); break; }
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                restartSoon(800);
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                micDenied = !hasMic();
                stopListening(micDenied ? null : "The speech recognition service is not allowed to use the microphone.");
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                stopListening("Your phone's speech recogniser could not work offline in "
                        + (malayalam() ? "Malayalam" : "English") + ". Download its offline language pack "
                        + "(Settings > voice typing or speech recognition), or connect the phone to the internet.");
                break;
            case SpeechRecognizer.ERROR_AUDIO:
                stopListening("The microphone is busy. Another app may be using it.");
                break;
            default:
                stopListening("Speech recognition stopped (error " + error + "). Tap Listen to try again.");
                break;
        }
    }
}
