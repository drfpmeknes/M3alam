# Application Android M3alam

L'application affiche le site https://drfpmeknes.github.io/M3alam/ et confie au téléphone
ce qu'une page web ne sait pas faire seule dans une application :

- 📞 **Appeler** : ouvre le clavier du téléphone avec le numéro de l'artisan ;
- 💬 **WhatsApp** : ouvre la discussion avec le message déjà écrit ;
- 🔗 **Partager** : menu de partage d'Android (WhatsApp, Messenger, SMS…) ; « Copier le lien » marche aussi ;
- 📷 **Photos** : galerie ou appareil photo pour la photo de profil et les réalisations ;
- ⬅️ **Retour** : ferme la photo, la fiche… puis quitte l'application ;
- 📶 écran « Pas de connexion Internet » avec un bouton **Réessayer** ;
- les autres sites (Facebook…) s'ouvrent dans leur application ou dans le navigateur.

## Télécharger l'APK

À chaque modification du dossier `android/` sur `main`, GitHub construit l'application
(onglet **Actions**, « Application Android ») et la publie toujours à la même adresse :

https://github.com/drfpmeknes/M3alam/releases/download/android/M3alam.apk

Le contenu (artisans, fiches, nouveautés du site) se met à jour tout seul :
**inutile de réinstaller l'application quand le site change**.

## Installer une nouvelle version de l'application

L'APK est signé avec une clé de test créée à chaque construction : pour installer une nouvelle
version, **désinstallez d'abord l'ancienne**. Pour le Play Store, il faudra une clé de signature
fixe, gardée dans les secrets du dépôt.

## Pour les développeurs

- `LienRouteur.java` décide où s'ouvre chaque lien ; ses tests (`LienRouteurTest.java`) tournent à
  chaque construction.
- La page peut savoir qu'elle est dans l'application : son « user agent » contient `M3alamApp/<version>`.
