package ma.drfp.m3alam;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.net.URISyntaxException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * L'application M3alam : affiche le site et confie au téléphone ce qu'une page web
 * ne sait pas faire seule dans une application (appeler, WhatsApp, partager, prendre une photo).
 */
public class MainActivity extends Activity {

    private static final int REQ_FICHIER = 1;
    private static final int TERRE = Color.parseColor("#3D2B1F");
    private static final int OR = Color.parseColor("#D4A853");
    private static final int ARGILE = Color.parseColor("#C8845A");
    private static final int DROITS_PHOTO =
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION;

    /** Rend navigator.share et navigator.clipboard du site utilisables dans l'application. */
    private static final String PONT_JS =
            "(function(){if(!window.M3alamAndroid||window.__m3alamApp)return;window.__m3alamApp=1;"
            + "navigator.share=function(d){d=d||{};M3alamAndroid.partager(String(d.title||''),"
            + "String(d.text||''),String(d.url||''));return Promise.resolve();};"
            + "navigator.canShare=function(){return true;};"
            + "try{var w=function(t){M3alamAndroid.copier(String(t));return Promise.resolve();};"
            + "if(navigator.clipboard){navigator.clipboard.writeText=w;}"
            + "else{Object.defineProperty(navigator,'clipboard',{value:{writeText:w},configurable:true});}"
            + "}catch(e){}})();";

    private FrameLayout racine;
    private WebView web;
    private ProgressBar barre;
    private View ecranAccueil;
    private View ecranHorsLigne;
    private boolean erreurPage;
    private ValueCallback<Uri[]> retourFichier;
    private File photoFichier;
    private Uri photoUri;

    // ───────────────────────────── Démarrage ─────────────────────────────

    @Override
    protected void onCreate(Bundle etat) {
        super.onCreate(etat);
        racine = new FrameLayout(this);
        racine.setBackgroundColor(TERRE);

        installerWebView();

        barre = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        barre.setMax(100);
        barre.setVisibility(View.GONE);
        racine.addView(barre, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP));

        ecranHorsLigne = construireHorsLigne();
        ecranHorsLigne.setVisibility(View.GONE);
        racine.addView(ecranHorsLigne, plein());

        ecranAccueil = construireAccueil();
        racine.addView(ecranAccueil, plein());

        setContentView(racine);
        racine.postDelayed(this::cacherAccueil, 12000);
        effacerAnciennesPhotos();

        if (etat != null && web.restoreState(etat) != null) {
            ecranAccueil.setVisibility(View.GONE);
        } else {
            String lien = lienDuSite(getIntent());
            web.loadUrl(lien != null ? lien : LienRouteur.SITE);
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void installerWebView() {
        web = new WebView(this);
        racine.addView(web, 0, plein());

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        // Les liens « nouvel onglet » passent par l'aiguillage ci-dessous au lieu d'être perdus
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " M3alamApp/" + version());

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        web.addJavascriptInterface(new Pont(), "M3alamAndroid");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String url = r.getUrl().toString();
                // Un cadre intégré à la page (vidéo, carte…) charge ses pages web sur place
                if (!r.isForMainFrame() && resteDansLeCadre(url)) return false;
                return aiguiller(url);
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return aiguiller(url);
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap icone) {
                erreurPage = false;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                barre.setVisibility(View.GONE);
                v.evaluateJavascript(PONT_JS, null);
                if (!erreurPage) {
                    ecranHorsLigne.setVisibility(View.GONE);
                    cacherAccueil();
                }
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) pageIndisponible();
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView v, int code, String description, String url) {
                if (Build.VERSION.SDK_INT < 23) pageIndisponible();
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                // Le moteur de la page s'est arrêté : on repart d'une page neuve au lieu de fermer l'application
                racine.removeView(web);
                web.destroy();
                installerWebView();
                web.loadUrl(LienRouteur.SITE);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int progression) {
                barre.setProgress(progression);
                barre.setVisibility(progression >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> retour,
                                             FileChooserParams params) {
                if (retourFichier != null) retourFichier.onReceiveValue(null);
                retourFichier = retour;
                ouvrirChoixFichier(params);
                return true;
            }
        });
    }

    // ─────────────────── Liens : appeler, WhatsApp, autres sites ───────────────────

    /** Vrai si l'application s'occupe elle-même du lien (la page reste affichée). */
    private boolean aiguiller(String url) {
        switch (LienRouteur.destination(url)) {
            case DANS_APPLI:
                return false;
            case TELEPHONE:
                if (!essayer(new Intent(Intent.ACTION_DIAL, Uri.parse(url.trim())))) {
                    toast("Aucune application de téléphone sur cet appareil", "لا يوجد تطبيق للاتصال على هذا الجهاز");
                }
                return true;
            case INTENT:
                ouvrirIntent(url.trim());
                return true;
            case EXTERNE:
                ouvrirAilleurs(url.trim());
                return true;
            default:
                return true;   // lien ignoré
        }
    }

    private static boolean resteDansLeCadre(String url) {
        String s = LienRouteur.schema(url);
        return "http".equals(s) || "https".equals(s)
                || LienRouteur.destination(url) == LienRouteur.Destination.DANS_APPLI;
    }

    /** wa.me, Facebook, mailto:, sms:… : ouverts par l'application du téléphone qui sait les lire. */
    private void ouvrirAilleurs(String url) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.addCategory(Intent.CATEGORY_BROWSABLE);
        if (essayer(i)) return;
        i.removeCategory(Intent.CATEGORY_BROWSABLE);
        if (essayer(i)) return;
        if ("whatsapp".equals(LienRouteur.schema(url))) {
            toast("WhatsApp n'est pas installé sur ce téléphone", "واتساب غير مثبت على هذا الهاتف");
        } else {
            toast("Aucune application ne peut ouvrir ce lien", "لا يوجد تطبيق يمكنه فتح هذا الرابط");
        }
    }

    /** Liens « intent:// » (WhatsApp en utilise) : décodés comme le fait Chrome. */
    private void ouvrirIntent(String url) {
        Intent i;
        try {
            i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
        } catch (URISyntaxException e) {
            toast("Lien impossible à ouvrir", "تعذر فتح هذا الرابط");
            return;
        }
        // Seulement une application qui accepte les liens, jamais un écran interne choisi par la page
        i.addCategory(Intent.CATEGORY_BROWSABLE);
        i.setComponent(null);
        i.setSelector(null);
        if (essayer(i)) return;

        String secours = i.getStringExtra("browser_fallback_url");
        if (secours != null) {
            if (LienRouteur.estLeSite(secours)) {
                web.loadUrl(secours);
                return;
            }
            if ("https".equals(LienRouteur.schema(secours)) || "http".equals(LienRouteur.schema(secours))) {
                ouvrirAilleurs(secours);
                return;
            }
        }
        String paquet = i.getPackage();
        if (paquet != null && !paquet.isEmpty()) {
            if (essayer(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + paquet)))) return;
            ouvrirAilleurs("https://play.google.com/store/apps/details?id=" + paquet);
            return;
        }
        toast("Aucune application ne peut ouvrir ce lien", "لا يوجد تطبيق يمكنه فتح هذا الرابط");
    }

    private boolean essayer(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    /** L'adresse d'une fiche ouverte depuis un lien (…/M3alam/?artisan=…), ou null. */
    private static String lienDuSite(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) {
            return null;
        }
        String url = intent.getData().toString();
        return LienRouteur.estLeSite(url) ? url : null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String lien = lienDuSite(intent);
        if (lien != null) web.loadUrl(lien);
    }

    // ───────────────────── Partager, copier (appelés par la page) ─────────────────────

    private class Pont {
        @JavascriptInterface
        public void partager(final String titre, final String texte, final String lien) {
            runOnUiThread(() -> partagerTexte(titre, texte, lien));
        }

        @JavascriptInterface
        public void copier(final String texte) {
            runOnUiThread(() -> {
                ClipboardManager presse = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (presse != null) presse.setPrimaryClip(ClipData.newPlainText("M3alam", texte));
            });
        }
    }

    private void partagerTexte(String titre, String texte, String lien) {
        String corps = texte == null ? "" : texte.trim();
        if (lien != null && !lien.isEmpty() && !corps.contains(lien)) {
            corps = corps.isEmpty() ? lien : corps + "\n" + lien;
        }
        Intent envoi = new Intent(Intent.ACTION_SEND);
        envoi.setType("text/plain");
        envoi.putExtra(Intent.EXTRA_TEXT, corps);
        if (titre != null && !titre.isEmpty()) envoi.putExtra(Intent.EXTRA_SUBJECT, titre);
        if (!essayer(Intent.createChooser(envoi, "Partager · مشاركة"))) {
            toast("Partage impossible sur ce téléphone", "تعذرت المشاركة على هذا الهاتف");
        }
    }

    // ───────────────────── Photos : galerie ou appareil photo ─────────────────────

    private void ouvrirChoixFichier(WebChromeClient.FileChooserParams params) {
        try {
            String type = typeAccepte(params);
            Intent contenu = new Intent(Intent.ACTION_GET_CONTENT);
            contenu.addCategory(Intent.CATEGORY_OPENABLE);
            contenu.setType(type);
            if (params != null && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                contenu.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            }
            Intent choix = Intent.createChooser(contenu, "Choisir une photo · اختيار صورة");
            if (type.startsWith("image/") || type.equals("*/*")) {
                Intent photo = intentPhoto();
                if (photo != null) choix.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{photo});
            }
            startActivityForResult(choix, REQ_FICHIER);
        } catch (Exception e) {
            rendreFichiers(null);
            toast("Impossible d'ouvrir le choix des photos", "تعذر فتح اختيار الصور");
        }
    }

    private static String typeAccepte(WebChromeClient.FileChooserParams params) {
        String[] types = params == null ? null : params.getAcceptTypes();
        boolean images = false, autres = false;
        if (types != null) {
            for (String t : types) {
                if (t == null) continue;
                for (String x : t.split(",")) {
                    String y = x.trim().toLowerCase(Locale.ROOT);
                    if (y.isEmpty()) continue;
                    if (y.startsWith("image/")) images = true;
                    else autres = true;
                }
            }
        }
        return images && !autres ? "image/*" : "*/*";
    }

    /** Prépare une prise de photo ; l'image ira dans photoFichier. */
    private Intent intentPhoto() {
        try {
            File dossier = new File(getCacheDir(), "photos");
            if (!dossier.exists() && !dossier.mkdirs()) return null;
            String nom = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
            photoFichier = new File(dossier, "photo_" + nom + ".jpg");
            photoUri = FileProvider.getUriForFile(this, getPackageName() + ".fichiers", photoFichier);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
            i.addFlags(DROITS_PHOTO);
            List<ResolveInfo> cameras = getPackageManager()
                    .queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (cameras.isEmpty()) {
                photoFichier = null;
                photoUri = null;
                return null;
            }
            // L'appareil photo est lancé depuis le menu de choix : on lui donne le droit d'écrire la photo
            for (ResolveInfo r : cameras) {
                grantUriPermission(r.activityInfo.packageName, photoUri, DROITS_PHOTO);
            }
            return i;
        } catch (Exception e) {
            photoFichier = null;
            photoUri = null;
            return null;
        }
    }

    /** Les photos prises pour la page restent dans le cache : celles de plus d'un jour sont effacées. */
    private void effacerAnciennesPhotos() {
        File[] photos = new File(getCacheDir(), "photos").listFiles();
        if (photos == null) return;
        long limite = System.currentTimeMillis() - 24L * 3600 * 1000;
        for (File f : photos) {
            if (f.isFile() && f.lastModified() < limite && !f.delete()) f.deleteOnExit();
        }
    }

    @Override
    protected void onActivityResult(int demande, int resultat, Intent donnees) {
        if (demande != REQ_FICHIER) {
            super.onActivityResult(demande, resultat, donnees);
            return;
        }
        List<Uri> choisis = new ArrayList<>();
        if (resultat == RESULT_OK) {
            if (donnees != null && donnees.getClipData() != null) {
                ClipData c = donnees.getClipData();
                for (int k = 0; k < c.getItemCount(); k++) {
                    Uri u = c.getItemAt(k).getUri();
                    if (u != null) choisis.add(u);
                }
            }
            if (choisis.isEmpty() && donnees != null && donnees.getData() != null) {
                choisis.add(donnees.getData());
            }
            if (choisis.isEmpty() && photoFichier != null && photoFichier.length() > 0) {
                choisis.add(photoUri);
            }
        }
        rendreFichiers(choisis.isEmpty() ? null : choisis.toArray(new Uri[0]));
    }

    private void rendreFichiers(Uri[] choisis) {
        if (retourFichier != null) retourFichier.onReceiveValue(choisis);
        retourFichier = null;
        photoFichier = null;
        photoUri = null;
    }

    // ───────────────────── Écrans « chargement » et « hors connexion » ─────────────────────

    private View construireAccueil() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(TERRE);
        v.setClickable(true);

        SpannableString nom = new SpannableString("M3alam");
        nom.setSpan(new ForegroundColorSpan(OR), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        nom.setSpan(new ForegroundColorSpan(Color.WHITE), 2, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView logo = texte("", 44, Color.WHITE, false);
        logo.setText(nom);
        logo.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        v.addView(logo);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(30), dp(30));
        lp.topMargin = dp(26);
        v.addView(new ProgressBar(this), lp);
        return v;
    }

    private void cacherAccueil() {
        if (ecranAccueil.getVisibility() != View.VISIBLE) return;
        ecranAccueil.animate().alpha(0f).setDuration(250)
                .withEndAction(() -> ecranAccueil.setVisibility(View.GONE)).start();
    }

    private View construireHorsLigne() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setBackgroundColor(TERRE);
        v.setPadding(dp(32), dp(32), dp(32), dp(32));
        v.setClickable(true);

        v.addView(texte("Pas de connexion Internet", 22, Color.WHITE, true));
        v.addView(texte("لا يوجد اتصال بالإنترنت", 18, OR, true), marge(8));
        v.addView(texte("Vérifiez le Wi-Fi ou les données mobiles, puis réessayez.",
                15, Color.parseColor("#E8DCCF"), false), marge(16));

        Button bouton = new Button(this);
        bouton.setText("Réessayer  ·  إعادة المحاولة");
        bouton.setAllCaps(false);
        bouton.setTextColor(Color.WHITE);
        bouton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        GradientDrawable fond = new GradientDrawable();
        fond.setColor(ARGILE);
        fond.setCornerRadius(dp(14));
        bouton.setBackground(fond);
        bouton.setPadding(dp(28), dp(12), dp(28), dp(12));
        bouton.setOnClickListener(x -> reessayer());
        v.addView(bouton, marge(28));
        return v;
    }

    private void pageIndisponible() {
        erreurPage = true;
        barre.setVisibility(View.GONE);
        ecranAccueil.setVisibility(View.GONE);
        ecranHorsLigne.setVisibility(View.VISIBLE);
    }

    private void reessayer() {
        ecranHorsLigne.setVisibility(View.GONE);
        String url = web.getUrl();
        web.loadUrl(url != null && LienRouteur.estLeSite(url) ? url : LienRouteur.SITE);
    }

    // ───────────────────────────── Bouton Retour ─────────────────────────────

    /** Ferme d'abord ce qui est ouvert dans le site (photo, fiche…), puis quitte. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (ecranHorsLigne.getVisibility() != View.VISIBLE && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    // ───────────────────────────── Cycle de vie ─────────────────────────────

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onPause() {
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle etat) {
        super.onSaveInstanceState(etat);
        web.saveState(etat);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            racine.removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }

    // ───────────────────────────── Utilitaires ─────────────────────────────

    private TextView texte(String s, int sp, int couleur, boolean gras) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(couleur);
        t.setGravity(Gravity.CENTER);
        if (gras) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams marge(int haut) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(haut);
        return lp;
    }

    private static FrameLayout.LayoutParams plein() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Message court, en français puis en arabe (comme le site). */
    private void toast(String francais, String arabe) {
        Toast.makeText(this, francais + "\n" + arabe, Toast.LENGTH_LONG).show();
    }

    @SuppressWarnings("deprecation")
    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1";
        }
    }
}
