package ca.sillage.browser;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.http.SslError;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final int PAPER = Color.rgb(247,246,241), WHITE = Color.WHITE;
    private static final int INK = Color.rgb(25,43,38), MUTED = Color.rgb(91,110,102);
    private static final int TEAL = Color.rgb(36,105,93), PALE = Color.rgb(231,239,226);
    private static final int LINE = Color.rgb(222,227,218), CLAY = Color.rgb(153,82,57);
    private static final int[] DURATIONS = {5,10,15,20};
    private static final int[] BUDGETS = {15,30,45,60};
    private static final long MIN = FocusPolicy.MINUTE;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private FrameLayout stage;
    private LinearLayout chrome;
    private View overlay;
    private volatile WebView web;
    private volatile boolean active;
    private boolean foreground, sound, haptic, settingsOpen, blockedOpen;
    private long deadline, allotted, lastTick, used, cooldownUntil;
    private int duration, budget, nextBudget;
    private String day, blockedUrl = "", notice = "", pendingUrl = "", intention = "";
    private TextView timer, homeTime, homeHint, startButton, sessionLabel;
    private ProgressBar dailyProgress, pageProgress;
    private EditText address, purpose;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            account();
            if (active && (SystemClock.elapsedRealtime() >= deadline || used >= budget * MIN)) {
                endSession(used >= budget * MIN ? "Budget quotidien atteint." : "Ta session est terminée.");
            }
            updateMetrics();
            handler.postDelayed(this, 500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("sillage_focus", MODE_PRIVATE);
        duration = prefs.getInt("duration", 10);
        budget = prefs.getInt("budget", 30);
        nextBudget = prefs.getInt("nextBudget", budget);
        day = prefs.getString("day","");
        used = prefs.getLong("used",0);
        cooldownUntil = prefs.getLong("cooldownUntil",0);
        sound = prefs.getBoolean("sound",true);
        haptic = prefs.getBoolean("haptic",true);
        rollDay();
        setupServiceWorkerPolicy();
        buildRoot();
        receiveIntent(getIntent());
        showHome();
        handler.post(ticker);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        receiveIntent(intent);
        if (!active && !settingsOpen) showHome();
    }

    private void receiveIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return;
        String link = intent.getDataString();
        if (active) { navigate(link); return; }
        if (NavigationPolicy.decide(link) == NavigationPolicy.Decision.ALLOW) {
            pendingUrl = link;
            notice = "Lien prêt : " + NavigationPolicy.host(link) + ".";
        } else {
            pendingUrl = "";
            notice = NavigationPolicy.decide(link) == NavigationPolicy.Decision.BLOCKED
                    ? "Ce site fait partie des domaines bloqués."
                    : "Sillage n’ouvre que des pages HTTPS.";
        }
    }

    private void rollDay() {
        String today = LocalDate.now().toString();
        if (!today.equals(day)) {
            day = today; used = 0; budget = nextBudget;
            save();
        }
    }
    private void save() {
        prefs.edit().putString("day",day).putLong("used",used)
                .putInt("budget",budget).putInt("nextBudget",nextBudget)
                .putInt("duration",duration).putBoolean("sound",sound).putBoolean("haptic",haptic)
                .putLong("cooldownUntil",cooldownUntil).apply();
    }
    private void account() {
        rollDay();
        long now = SystemClock.elapsedRealtime();
        if (active && foreground && lastTick > 0) {
            long elapsed = Math.max(0, Math.min(now,deadline)-lastTick);
            if (elapsed > 0) {
                used = FocusPolicy.addUsage(used, elapsed, budget * MIN);
                save();
            }
        }
        lastTick = now;
    }

    @Override protected void onResume() {
        super.onResume();
        rollDay();
        foreground = true; lastTick = SystemClock.elapsedRealtime();
        if (active && (lastTick >= deadline || used >= budget*MIN)) endSession("Ta session est terminée.");
        else if (web != null && !blockedOpen && !settingsOpen) { web.onResume(); web.resumeTimers(); }
        updateMetrics();
    }
    @Override protected void onPause() {
        account(); foreground = false;
        if (web != null) { web.onPause(); web.pauseTimers(); }
        super.onPause();
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(ticker);
        account(); destroyWeb();
        super.onDestroy();
    }

    private int dp(float value) { return Math.round(getResources().getDisplayMetrics().density * value); }
    private GradientDrawable bg(int fill, float radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill); d.setCornerRadius(dp(radius));
        if (stroke != Color.TRANSPARENT) d.setStroke(dp(1),stroke);
        return d;
    }
    private TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l;
    }
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL); return l;
    }
    private void pad(View v, int a, int b, int c, int d) { v.setPadding(dp(a),dp(b),dp(c),dp(d)); }
    private void gap(LinearLayout l, int h) { l.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h))); }
    private void line(LinearLayout l) { View v = new View(this); v.setBackgroundColor(LINE); l.addView(v,new LinearLayout.LayoutParams(-1,dp(1))); }
    private TextView action(String label, int color, int fill, Runnable run) {
        TextView t = text(label,15,color,true);
        t.setGravity(Gravity.CENTER); pad(t,12,12,12,12); t.setMinHeight(dp(48));
        t.setBackground(bg(fill,17,Color.TRANSPARENT)); t.setClickable(true); t.setFocusable(true);
        t.setOnClickListener(v -> { feedback(v); run.run(); });
        return t;
    }
    private void feedback(View view) {
        if (haptic) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (sound) view.playSoundEffect(SoundEffectConstants.CLICK);
    }
    private void addWeighted(LinearLayout l, View v) { l.addView(v,new LinearLayout.LayoutParams(0,-2,1)); }
    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused != null) {
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focused.getWindowToken(),0);
            focused.clearFocus();
        }
    }

    private void buildRoot() {
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        stage = new FrameLayout(this);
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        pageProgress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        pageProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        pageProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(LINE));
        pageProgress.setMax(100); pageProgress.setVisibility(View.GONE);
        root.addView(pageProgress,new LinearLayout.LayoutParams(-1,dp(3)));
        chrome = column(); chrome.setBackgroundColor(PAPER);
        pad(chrome,16,9,16,8);
        root.addView(chrome,new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,insets) -> {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(sys.left,sys.top,sys.right,Math.max(sys.bottom,ime.bottom));
                return insets;
            });
            root.requestApplyInsets();
        }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    private EditText input(String hint, boolean url) {
        EditText e = new EditText(this);
        e.setTextSize(16); e.setTextColor(INK); e.setHintTextColor(MUTED);
        e.setSingleLine(true); e.setHint(hint);
        e.setInputType(url ? (android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI)
            : (android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        e.setImeOptions(url ? EditorInfo.IME_ACTION_GO : EditorInfo.IME_ACTION_DONE);
        e.setSelectAllOnFocus(url); e.setBackground(bg(WHITE,18,LINE)); pad(e,15,12,15,12);
        e.setMinHeight(dp(52));
        return e;
    }

    private void clearOverlay() {
        if (overlay != null) { stage.removeView(overlay); overlay = null; }
    }
    private void overlayContent(View body, boolean bottom) {
        clearOverlay();
        overlay = body;
        stage.addView(body,new FrameLayout.LayoutParams(-1,bottom ? -2 : -1,bottom ? Gravity.BOTTOM : Gravity.TOP));
    }
    private void showHome() {
        settingsOpen = false; blockedOpen = false;
        chrome.removeAllViews(); address = null; timer = null; sessionLabel = null;
        pageProgress.setVisibility(View.GONE);
        stage.removeAllViews(); overlay = null;
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true);
        LinearLayout body = column(); body.setGravity(Gravity.CENTER_VERTICAL); pad(body,30,28,30,24);
        ScrollView.LayoutParams sp = new ScrollView.LayoutParams(-1,-1);
        scroll.addView(body,sp);
        TextView brand = text("Sillage",18,TEAL,true); body.addView(brand);
        gap(body,20);
        Wave wave = new Wave(this);
        body.addView(wave,new LinearLayout.LayoutParams(dp(96),dp(76)));
        gap(body,18);
        TextView heading = text("Naviguer.\nPuis partir.",42,INK,true); heading.setLetterSpacing(-.035f); body.addView(heading);
        gap(body,14);
        body.addView(text("Un moment sur le Web, avec une intention.",17,MUTED,false));
        gap(body,30);
        LinearLayout card = column(); card.setBackground(bg(WHITE,24,LINE)); pad(card,20,20,20,20);
        card.addView(text("TON TEMPS AUJOURD’HUI",12,MUTED,true)); gap(card,12);
        homeTime = text("",34,INK,true); card.addView(homeTime); gap(card,12);
        dailyProgress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        dailyProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        dailyProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(LINE));
        dailyProgress.setMax(1000); card.addView(dailyProgress,new LinearLayout.LayoutParams(-1,dp(7))); gap(card,10);
        homeHint = text("",14,MUTED,false); card.addView(homeHint);
        body.addView(card,new LinearLayout.LayoutParams(-1,-2)); gap(body,16);
        if (!notice.trim().isEmpty()) body.addView(text(notice,14,CLAY,true));
        overlayContent(scroll,false);
        line(chrome); gap(chrome,11);
        chrome.addView(text("Quelle est ton intention ?",14,INK,true)); gap(chrome,8);
        purpose = input("Ex. trouver une recette…",false); chrome.addView(purpose,new LinearLayout.LayoutParams(-1,-2)); gap(chrome,9);
        LinearLayout controls = row();
        startButton = action("Commencer · " + duration + " min",WHITE,TEAL,this::startSession);
        controls.addView(startButton,new LinearLayout.LayoutParams(0,dp(53),1));
        View spacer = new View(this); controls.addView(spacer,new LinearLayout.LayoutParams(dp(8),1));
        controls.addView(iconAction("settings","Options",this::showSettings),new LinearLayout.LayoutParams(dp(64),dp(53)));
        chrome.addView(controls); gap(chrome,3);
        updateMetrics();
    }

    private void updateMetrics() {
        if (prefs == null) return;
        long remaining = FocusPolicy.remaining(budget*MIN,used);
        long rest = Math.max(0,cooldownUntil-System.currentTimeMillis());
        if (homeTime != null) homeTime.setText((used/MIN) + " / " + budget + " min");
        if (dailyProgress != null) dailyProgress.setProgress((int)Math.min(1000,(1000L*used)/(Math.max(1,budget)*MIN)));
        if (!active) {
            if (homeHint != null) homeHint.setText(remaining == 0 ? "C’est tout pour aujourd’hui. Reviens demain." :
                rest > 0 ? "Pause en cours · " + FocusPolicy.clock(rest) : FocusPolicy.clock(remaining) + " disponibles.");
            if (startButton != null) {
                boolean ready = FocusPolicy.canStart(System.currentTimeMillis(),cooldownUntil,budget*MIN,used);
                startButton.setEnabled(ready);
                startButton.setAlpha(ready ? 1f : .55f);
                startButton.setText(rest > 0 ? "Pause · " + FocusPolicy.clock(rest) :
                    remaining == 0 ? "À demain" : "Commencer · " + duration + " min");
            }
        } else if (timer != null) {
            long r = Math.max(0,Math.min(deadline-SystemClock.elapsedRealtime(),remaining));
            timer.setText(FocusPolicy.clock(r));
            timer.setTextColor(r <= MIN ? CLAY : TEAL);
            if (sessionLabel != null) sessionLabel.setText(r<=MIN ? "Dernière minute" : "Temps restant");
        }
    }

    private void startSession() {
        account();
        if (!FocusPolicy.canStart(System.currentTimeMillis(),cooldownUntil,budget*MIN,used)) return;
        intention = purpose == null ? "" : purpose.getText().toString().trim();
        if (intention.isEmpty()) { purpose.setError("Donne une intention à cette session."); purpose.requestFocus(); return; }
        allotted = FocusPolicy.permittedDuration(duration*MIN,budget*MIN,used);
        if (allotted <= 0) return;
        hideKeyboard();
        active = true; deadline = SystemClock.elapsedRealtime()+allotted;
        lastTick = SystemClock.elapsedRealtime();
        // Persist a conservative reservation so force-closing the app is not an immediate bypass.
        cooldownUntil = FocusPolicy.reserveBreak(System.currentTimeMillis(),allotted);
        prefs.edit().putLong("cooldownUntil",cooldownUntil).commit();
        notice = ""; settingsOpen = false; blockedOpen = false;
        homeTime=null; homeHint=null; dailyProgress=null; startButton=null;
        clearOverlay(); stage.removeAllViews(); initWeb(); showBrowserChrome(); showReady();
        if (!pendingUrl.trim().isEmpty()) { String link=pendingUrl; pendingUrl=""; navigate(link); }
    }

    private void endSession(String reason) {
        if (!active) return;
        account(); active=false;
        cooldownUntil = FocusPolicy.finishBreak(System.currentTimeMillis());
        prefs.edit().putLong("cooldownUntil",cooldownUntil).putLong("used",used).commit();
        hideKeyboard(); destroyWeb();
        intention=""; blockedUrl=""; pendingUrl="";
        notice=reason + " Prends une pause de deux minutes.";
        showHome();
    }
    private void destroyWeb() {
        WebView w = web; web = null;
        if (w != null) {
            w.stopLoading(); w.onPause(); w.pauseTimers();
            ViewGroup parent = (ViewGroup)w.getParent();
            if (parent != null) parent.removeView(w);
            w.destroy();
        }
    }

    private void initWeb() {
        WebView w = new WebView(this);
        web=w;
        w.setBackgroundColor(WHITE);
        android.webkit.WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false); s.setAllowUniversalAccessFromFileURLs(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false); s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setGeolocationEnabled(false); s.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w,false);
        w.setWebViewClient(new Client());
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view,int progress) {
                if (view!=web || !active) return;
                pageProgress.setVisibility(progress<100 && !blockedOpen && !settingsOpen ? View.VISIBLE : View.GONE);
                pageProgress.setProgress(progress);
            }
            @Override public void onPermissionRequest(PermissionRequest r) { r.deny(); }
            @Override public boolean onCreateWindow(WebView v,boolean dialog,boolean gesture,android.os.Message resultMsg) { return false; }
            @Override public void onGeolocationPermissionsShowPrompt(String origin,android.webkit.GeolocationPermissions.Callback callback) { callback.invoke(origin,false,false); }
        });
        w.setDownloadListener((url,agent,disposition,mime,length) -> showNotice("Téléchargements non pris en charge dans cette version.",url));
        stage.addView(w,new FrameLayout.LayoutParams(-1,-1));
        if (foreground) { w.onResume(); w.resumeTimers(); }
    }
    private static WebResourceResponse deny() {
        byte[] bytes = "Accès bloqué par Sillage.".getBytes(StandardCharsets.UTF_8);
        Map<String,String> headers = new HashMap<>();
        headers.put("Cache-Control","no-store");
        return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",headers,new ByteArrayInputStream(bytes));
    }
    private void setupServiceWorkerPolicy() {
        ServiceWorkerController sw=ServiceWorkerController.getInstance();
        sw.getServiceWorkerWebSettings().setAllowFileAccess(false);
        sw.getServiceWorkerWebSettings().setAllowContentAccess(false);
        sw.setServiceWorkerClient(new ServiceWorkerClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
                return NavigationPolicy.decide(request.getUrl().toString()) == NavigationPolicy.Decision.BLOCKED ? deny() : null;
            }
        });
    }
    private boolean guard(WebView view,String url,boolean main) {
        if (!active || view!=web) return true;
        NavigationPolicy.Decision d=NavigationPolicy.decide(url);
        if (d == NavigationPolicy.Decision.ALLOW) return false;
        if (main) showNotice(d == NavigationPolicy.Decision.BLOCKED ? "Ce site est bloqué." : "Cette adresse n’est pas autorisée.",url);
        return true;
    }
    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req) {
            // Allow ordinary embedded data/blob frames, never launch native intents.
            if (!req.isForMainFrame()) return NavigationPolicy.decide(req.getUrl().toString())==NavigationPolicy.Decision.BLOCKED;
            return guard(view,req.getUrl().toString(),true);
        }
        @Override public boolean shouldOverrideUrlLoading(WebView view,String url) { return guard(view,url,true); }
        @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req) {
            String url=req.getUrl().toString();
            NavigationPolicy.Decision d=NavigationPolicy.decide(url);
            if (!active || view!=web || d==NavigationPolicy.Decision.BLOCKED || (req.isForMainFrame() && d!=NavigationPolicy.Decision.ALLOW)) {
                if (req.isForMainFrame() && active && view==web) handler.post(() -> {
                    if (active && view==web) showNotice(d==NavigationPolicy.Decision.BLOCKED ? "Ce site est bloqué." : "Cette adresse n’est pas autorisée.",url);
                });
                return deny();
            }
            return null;
        }
        @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon) {
            if (guard(view,url,true)) { view.stopLoading(); return; }
            if (address!=null && !address.hasFocus()) address.setText(url);
        }
        @Override public void onPageCommitVisible(WebView view,String url) {
            if (guard(view,url,true)) { view.stopLoading(); return; }
            if (address!=null && !address.hasFocus()) address.setText(url);
        }
        @Override public void onPageFinished(WebView view,String url) {
            if (!active || view!=web) return;
            if (NavigationPolicy.decide(url)!=NavigationPolicy.Decision.ALLOW) { view.stopLoading(); guard(view,url,true); return; }
            if (address!=null && !address.hasFocus() && !blockedOpen) address.setText(url);
            pageProgress.setVisibility(View.GONE);
        }
        @Override public void onReceivedSslError(WebView view,SslErrorHandler handler,SslError error) {
            handler.cancel();
            if (view==web && active) showNotice("Connexion sécurisée impossible.",error.getUrl());
        }
        @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error) {
            if (view==web && active && request.isForMainFrame() && !blockedOpen)
                showNotice("Impossible de charger cette page.",request.getUrl().toString());
        }
    }

    private void showBrowserChrome() {
        chrome.removeAllViews();
        startButton=null;
        LinearLayout strip=row();
        sessionLabel=text("Temps restant",12,MUTED,true); strip.addView(sessionLabel);
        timer=text("",16,TEAL,true); timer.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2,-2); tp.leftMargin=dp(8); strip.addView(timer,tp);
        View space=new View(this); strip.addView(space,new LinearLayout.LayoutParams(0,1,1));
        TextView stop=action("Terminer",TEAL,PALE,()->endSession("Session terminée."));
        stop.setMinHeight(dp(40)); pad(stop,12,7,12,7); strip.addView(stop,new LinearLayout.LayoutParams(-2,dp(40)));
        chrome.addView(strip); gap(chrome,8);
        LinearLayout search=row(); search.setBackground(bg(WHITE,19,LINE)); pad(search,8,0,4,0);
        address=input("Adresse ou recherche",true); address.setBackgroundColor(Color.TRANSPARENT); pad(address,8,12,4,12);
        search.addView(address,new LinearLayout.LayoutParams(0,dp(52),1));
        TextView go=action("Aller",TEAL,PALE,()->submitAddress()); go.setMinHeight(dp(44));
        search.addView(go,new LinearLayout.LayoutParams(dp(58),dp(44)));
        address.setOnEditorActionListener((v,actionId,event)-> {
            if (actionId==EditorInfo.IME_ACTION_GO) { submitAddress(); return true; } return false;
        });
        chrome.addView(search); gap(chrome,6);
        LinearLayout nav=row();
        addWeighted(nav,iconAction("back","Retour",this::back));
        addWeighted(nav,iconAction("forward","Suivant",()-> { if (web!=null && web.canGoForward()) { closeOverlay(); web.goForward(); } }));
        addWeighted(nav,iconAction("refresh","Actualiser",()-> { if (web!=null && web.getUrl()!=null) navigate(web.getUrl()); }));
        addWeighted(nav,iconAction("search","Chercher",()-> { address.requestFocus(); address.selectAll(); ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(address,InputMethodManager.SHOW_IMPLICIT); }));
        addWeighted(nav,iconAction("settings","Options",this::showSettings));
        chrome.addView(nav); updateMetrics();
    }
    private void submitAddress() { if (address!=null) { String url=NavigationPolicy.fromInput(address.getText().toString()); hideKeyboard(); if (!url.isEmpty()) navigate(url); } }
    private void navigate(String url) {
        if (!active || web==null) return;
        if (guard(web,url,true)) return;
        closeOverlay(); if (address!=null) address.setText(url);
        web.loadUrl(url);
    }
    private void showReady() {
        LinearLayout body=column(); body.setBackgroundColor(PAPER); body.setGravity(Gravity.CENTER_VERTICAL); pad(body,30,20,30,20);
        body.addView(text("Une chose à la fois.",35,INK,true)); gap(body,16);
        body.addView(text("Ton intention",13,MUTED,true)); gap(body,6);
        body.addView(text(intention,22,TEAL,true)); gap(body,16);
        body.addView(text("Utilise la barre en bas pour chercher ou ouvrir un site.",16,MUTED,false));
        overlayContent(body,false);
    }
    private void showNotice(String message,String url) {
        if (!active) return;
        blockedOpen=true; settingsOpen=false; blockedUrl=url;
        hideKeyboard();
        if (web!=null) { web.stopLoading(); web.onPause(); web.pauseTimers(); }
        pageProgress.setVisibility(View.GONE);
        LinearLayout body=column(); body.setBackgroundColor(PAPER); body.setGravity(Gravity.CENTER_VERTICAL); pad(body,30,20,30,20);
        TextView tag=text(NavigationPolicy.decide(url)==NavigationPolicy.Decision.BLOCKED ? "PROTECTION ACTIVE" : "NAVIGATION",12,TEAL,true);
        body.addView(tag); gap(body,18);
        body.addView(text(message,34,INK,true)); gap(body,12);
        String host=NavigationPolicy.host(url);
        if (!host.trim().isEmpty()) { body.addView(text(host,18,TEAL,true)); gap(body,14); }
        body.addView(text(NavigationPolicy.decide(url)==NavigationPolicy.Decision.BLOCKED
                ? "Reddit et Facebook, ainsi que leurs domaines associés, ne sont pas accessibles dans Sillage. Reviens à ton intention."
                : "Essaie une autre adresse HTTPS ou utilise la barre de recherche.",16,MUTED,false));
        overlayContent(body,false);
        if (address!=null) address.setText(url);
    }
    private void closeOverlay() {
        clearOverlay(); blockedOpen=false; settingsOpen=false; blockedUrl="";
        if (web!=null && foreground) { web.onResume(); web.resumeTimers(); }
    }
    private void back() {
        hideKeyboard();
        if (settingsOpen) { closeSettings(); return; }
        if (blockedOpen) {
            // Do not reveal a potentially blocked document on a failed redirect.
            if (web!=null && NavigationPolicy.decide(web.getUrl())==NavigationPolicy.Decision.ALLOW) {
                closeOverlay(); address.setText(web.getUrl());
            } else {
                destroyWeb(); initWeb(); closeOverlay(); showReady(); address.setText("");
            }
            return;
        }
        if (web!=null && web.canGoBack()) { closeOverlay(); web.goBack(); }
        else if (active) endSession("Session terminée.");
        else super.onBackPressed();
    }
    @Override public void onBackPressed() { back(); }

    private void showSettings() {
        if (settingsOpen) { closeSettings(); return; }
        hideKeyboard(); settingsOpen=true;
        if (web!=null) { web.onPause(); web.pauseTimers(); }
        pageProgress.setVisibility(View.GONE);
        LinearLayout panel=column(); panel.setBackground(bg(WHITE,24,LINE)); pad(panel,20,18,20,14);
        panel.addView(text("Options",26,INK,true)); gap(panel,10);
        panel.addView(text("Durée d’une prochaine session",14,MUTED,true)); gap(panel,8);
        panel.addView(choices(DURATIONS,duration,value->{duration=value;save();refreshSettings();}));
        gap(panel,18);
        panel.addView(text("Budget à partir de demain",14,MUTED,true)); gap(panel,8);
        panel.addView(choices(BUDGETS,nextBudget,value->{nextBudget=value;save();refreshSettings();}));
        gap(panel,16);
        panel.addView(text("Budget actuel : "+budget+" min/jour. Pause obligatoire : 2 min.",13,MUTED,false));
        gap(panel,16);
        LinearLayout toggles=row();
        addWeighted(toggles,action(sound?"Son · activé":"Son · désactivé",TEAL,PALE,()->{sound=!sound;save();refreshSettings();}));
        View spacer=new View(this); toggles.addView(spacer,new LinearLayout.LayoutParams(dp(6),1));
        addWeighted(toggles,action(haptic?"Vibration · oui":"Vibration · non",TEAL,PALE,()->{haptic=!haptic;save();refreshSettings();}));
        panel.addView(toggles); gap(panel,16);
        panel.addView(text("Reddit et Facebook : blocage permanent. Aucun bouton pour le désactiver.",13,MUTED,false));
        gap(panel,12);
        panel.addView(action("Fermer",WHITE,TEAL,this::closeSettings));
        ScrollView scroll=new ScrollView(this); scroll.setBackgroundColor(PAPER); scroll.addView(panel);
        FrameLayout sheet=new FrameLayout(this); sheet.setBackgroundColor(PAPER);
        sheet.addView(scroll,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        overlayContent(sheet,false);
    }
    private interface Choice { void picked(int value); }
    private LinearLayout choices(int[] values,int current,Choice c) {
        LinearLayout list=row();
        for (int i=0;i<values.length;i++) {
            int v=values[i];
            if (i>0) list.addView(new View(this),new LinearLayout.LayoutParams(dp(6),1));
            addWeighted(list,action(v+" min",v==current?WHITE:INK,v==current?TEAL:PALE,()->c.picked(v)));
        }
        return list;
    }
    private void refreshSettings() { settingsOpen=false; showSettings(); }
    private void closeSettings() {
        settingsOpen=false;
        if (!active) { showHome(); return; }
        if (blockedOpen) { showNotice("Navigation interrompue.",blockedUrl); return; }
        closeOverlay();
        if (web==null || web.getUrl()==null) showReady();
    }
    private View iconAction(String glyph,String label,Runnable run) {
        LinearLayout button=column(); button.setGravity(Gravity.CENTER); pad(button,1,4,1,4);
        button.setBackground(bg(PAPER,12,Color.TRANSPARENT)); button.setMinimumHeight(dp(52));
        button.setContentDescription(label); button.setClickable(true); button.setFocusable(true);
        Icon icon=new Icon(this,glyph);
        button.addView(icon,new LinearLayout.LayoutParams(dp(24),dp(24)));
        gap(button,3);
        TextView labelView=text(label,11,MUTED,false); labelView.setGravity(Gravity.CENTER);
        button.addView(labelView);
        button.setOnClickListener(v->{feedback(v);run.run();});
        return button;
    }

    private final class Wave extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Wave(android.content.Context c){ super(c); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        @Override protected void onDraw(Canvas c) {
            c.save(); c.scale(getWidth()/96f,getHeight()/76f);
            p.setStyle(Paint.Style.FILL); p.setColor(PALE); c.drawRoundRect(0,0,96,76,23,23,p);
            p.setColor(TEAL); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3.8f); p.setStrokeCap(Paint.Cap.ROUND);
            Path path=new Path(); path.moveTo(17,41); path.cubicTo(28,20,36,27,47,40); path.cubicTo(58,53,67,55,80,33); c.drawPath(path,p);
            path.reset(); path.moveTo(17,57); path.cubicTo(31,44,40,50,48,55); path.cubicTo(63,65,72,49,80,47); c.drawPath(path,p);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(188,212,143)); c.drawCircle(78,16,5,p); c.restore();
        }
    }
    private final class Icon extends View {
        final String kind; final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(android.content.Context c,String kind){ super(c); this.kind=kind; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void drawPath(Canvas c,float... points) { Path q=new Path(); q.moveTo(points[0],points[1]); for(int i=2;i<points.length;i+=2) q.lineTo(points[i],points[i+1]); c.drawPath(q,p); }
        @Override protected void onDraw(Canvas c) {
            c.save(); c.scale(getWidth()/24f,getHeight()/24f);
            p.setColor(TEAL); p.setStrokeWidth(1.8f); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            switch(kind) {
                case "back": drawPath(c,14.7f,5,7.7f,12,14.7f,19); break;
                case "forward": drawPath(c,9.3f,5,16.3f,12,9.3f,19); break;
                case "refresh": c.drawArc(4.5f,4.5f,19.5f,19.5f,35,305,false,p); drawPath(c,19.5f,4,19.5f,10,13.5f,10); break;
                case "search": c.drawCircle(10,10,5.8f,p); drawPath(c,14.5f,14.5f,20,20); break;
                default:
                    drawPath(c,4,7,20,7); drawPath(c,4,12,20,12); drawPath(c,4,17,20,17);
                    p.setStyle(Paint.Style.FILL); c.drawCircle(9,7,2.6f,p); c.drawCircle(15,12,2.6f,p); c.drawCircle(11,17,2.6f,p);
            }
            c.restore();
        }
    }
}
