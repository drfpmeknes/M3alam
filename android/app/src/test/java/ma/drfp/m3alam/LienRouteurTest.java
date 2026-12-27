package ma.drfp.m3alam;

import static ma.drfp.m3alam.LienRouteur.Destination.DANS_APPLI;
import static ma.drfp.m3alam.LienRouteur.Destination.EXTERNE;
import static ma.drfp.m3alam.LienRouteur.Destination.IGNORER;
import static ma.drfp.m3alam.LienRouteur.Destination.INTENT;
import static ma.drfp.m3alam.LienRouteur.Destination.TELEPHONE;
import static ma.drfp.m3alam.LienRouteur.destination;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Où part chaque lien touché dans l'application. */
public class LienRouteurTest {

    @Test
    public void lesPagesDuSiteRestentDansLApplication() {
        assertEquals(DANS_APPLI, destination(LienRouteur.SITE));
        assertEquals(DANS_APPLI, destination("https://drfpmeknes.github.io/M3alam"));
        assertEquals(DANS_APPLI, destination("https://drfpmeknes.github.io/M3alam/?artisan=a1700000000003"));
        assertEquals(DANS_APPLI, destination("https://drfpmeknes.github.io/M3alam/?artisan=a17&avis=1#avis"));
        assertEquals(DANS_APPLI, destination("https://drfpmeknes.github.io/M3alam#access_token=x&type=signup"));
        assertEquals(DANS_APPLI, destination("https://DRFPMEKNES.GITHUB.IO/m3alam/"));
        assertEquals(DANS_APPLI, destination("https://drfpmeknes.github.io:443/M3alam/"));
        assertEquals(DANS_APPLI, destination("https://drfpmeknes.github.io./M3alam/"));
        assertEquals(DANS_APPLI, destination("about:blank"));
    }

    @Test
    public void whatsAppFacebookEtLesAutresSitesSortentDeLApplication() {
        assertEquals(EXTERNE, destination("https://wa.me/212667082339?text=Bonjour%20Khalid%2C%20j'ai%20trouv%C3%A9"));
        assertEquals(EXTERNE, destination("https://api.whatsapp.com/send?phone=212667082339&text=Salam"));
        assertEquals(EXTERNE, destination("https://www.facebook.com/sharer/sharer.php?u=https%3A%2F%2Fdrfpmeknes.github.io%2FM3alam%2F"));
        assertEquals(EXTERNE, destination("https://res.cloudinary.com/demo/image/upload/photo.jpg"));
        assertEquals(EXTERNE, destination("http://drfpmeknes.github.io/M3alam/"));
    }

    @Test
    public void lesFauxAirsDuSiteSortentAussi() {
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io/autre-projet/"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io/M3alamX/"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io/"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io?M3alam"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io.exemple.com/M3alam/"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io@exemple.com/M3alam/"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io:8443/M3alam/"));
        assertEquals(EXTERNE, destination("https://exemple.com/?u=https://drfpmeknes.github.io/M3alam/"));
        assertEquals(EXTERNE, destination("https://drfpmeknes.github.io\\@exemple.com/M3alam/"));
    }

    @Test
    public void telephoneMessagesEtApplications() {
        assertEquals(TELEPHONE, destination("tel:0667082339"));
        assertEquals(TELEPHONE, destination(" TEL:+212667082339 "));
        assertEquals(EXTERNE, destination("mailto:contact@exemple.ma"));
        assertEquals(EXTERNE, destination("sms:0667082339"));
        assertEquals(EXTERNE, destination("whatsapp://send?phone=212667082339&text=Salam"));
        assertEquals(EXTERNE, destination("geo:33.89,-5.55"));
        assertEquals(INTENT, destination("intent://send/?phone=212667082339#Intent;scheme=whatsapp;package=com.whatsapp;end"));
    }

    @Test
    public void lesLiensDangereuxOuIncompletsSontIgnores() {
        assertEquals(IGNORER, destination("file:///sdcard/Download/x.html"));
        assertEquals(IGNORER, destination("content://com.android.providers/x"));
        assertEquals(IGNORER, destination(null));
        assertEquals(IGNORER, destination(""));
        assertEquals(IGNORER, destination("/M3alam/"));
        assertEquals(IGNORER, destination("1tel:0600"));
    }
}
