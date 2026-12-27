package ma.drfp.m3alam;

import java.util.Locale;

/**
 * Décide où ouvrir un lien touché dans le site.
 * Sans aucune classe Android, pour pouvoir être testé sur un ordinateur (voir LienRouteurTest).
 */
final class LienRouteur {

    /** Le site affiché par l'application. */
    static final String HOTE = "drfpmeknes.github.io";
    static final String CHEMIN = "/M3alam";
    static final String SITE = "https://" + HOTE + CHEMIN + "/";

    enum Destination {
        /** Page du site M3alam : reste dans l'application. */
        DANS_APPLI,
        /** tel: : ouvre le clavier du téléphone avec le numéro déjà tapé. */
        TELEPHONE,
        /** intent: (lien spécial Android, utilisé par exemple par WhatsApp) : à décoder. */
        INTENT,
        /** Autre site (wa.me, Facebook…) ou autre application (mailto:, sms:, whatsapp:…). */
        EXTERNE,
        /** Lien refusé (fichiers du téléphone…) : on ne fait rien. */
        IGNORER
    }

    private LienRouteur() {
    }

    static Destination destination(String url) {
        if (url == null) return Destination.IGNORER;
        String u = url.trim();
        String schema = schema(u);
        if (schema == null) return Destination.IGNORER;
        switch (schema) {
            case "https":
                return estLeSite(u) ? Destination.DANS_APPLI : Destination.EXTERNE;
            case "about":
            case "data":
            case "blob":
            case "javascript":
                return Destination.DANS_APPLI;
            case "tel":
                return Destination.TELEPHONE;
            case "intent":
                return Destination.INTENT;
            case "file":
            case "content":
                return Destination.IGNORER;
            default:   // http, mailto, sms, whatsapp, geo, market…
                return Destination.EXTERNE;
        }
    }

    /** Le schéma en minuscules (« https », « tel »…), ou null s'il n'y en a pas. */
    static String schema(String u) {
        if (u == null) return null;
        int fin = u.indexOf(':');
        if (fin <= 0) return null;
        for (int k = 0; k < fin; k++) {
            char c = u.charAt(k);
            boolean lettre = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
            boolean autre = (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.';
            if (!lettre && !(k > 0 && autre)) return null;
        }
        return u.substring(0, fin).toLowerCase(Locale.ROOT);
    }

    /** Vrai pour https://drfpmeknes.github.io/M3alam… et rien d'autre (ni autre site, ni autre dossier). */
    static boolean estLeSite(String url) {
        if (url == null) return false;
        String u = url.trim();
        if (!u.regionMatches(true, 0, "https://", 0, 8)) return false;

        int debut = 8, finHote = u.length();
        for (int k = debut; k < u.length(); k++) {
            char c = u.charAt(k);
            if (c == '/' || c == '?' || c == '#' || c == '\\') {
                finHote = k;
                break;
            }
        }
        if (finHote < u.length() && u.charAt(finHote) == '\\') return false;

        String hote = u.substring(debut, finHote);
        if (hote.indexOf('@') >= 0) return false;            // « https://site@autre.com » : c'est autre.com
        int deuxPoints = hote.lastIndexOf(':');
        if (deuxPoints >= 0) {
            String port = hote.substring(deuxPoints + 1);
            if (!port.isEmpty() && !port.equals("443")) return false;
            hote = hote.substring(0, deuxPoints);
        }
        if (hote.endsWith(".")) hote = hote.substring(0, hote.length() - 1);
        if (!hote.equalsIgnoreCase(HOTE)) return false;

        String reste = u.substring(finHote);
        int finChemin = reste.length();
        for (int k = 0; k < reste.length(); k++) {
            char c = reste.charAt(k);
            if (c == '?' || c == '#') {
                finChemin = k;
                break;
            }
        }
        String chemin = reste.substring(0, finChemin);
        int n = CHEMIN.length();
        return chemin.regionMatches(true, 0, CHEMIN, 0, n)
                && (chemin.length() == n || chemin.charAt(n) == '/');
    }
}
