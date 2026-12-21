# Sillage — navigateur Android intentionnel

Un navigateur conçu pour le pouce et pour les visites courtes. Interface native originale, inspirée du principe de navigation à une main d'Opera Touch, sans reprendre ses éléments visuels ou son identité.

## Principes

- **Tout en bas.** Adresse, recherche, retour, suivant, actualisation, options et fin de session restent accessibles depuis la barre inférieure. Le contenu occupe le reste de l'écran.
- **Un onglet, une intention.** L'accueil demande ce que l'on souhaite accomplir avant d'ouvrir le Web. Aucun fil d'actualités ni raccourci algorithmique.
- **Limites.** Sessions de 5, 10 (défaut), 15 ou 20 minutes, limitées au budget quotidien restant (30 minutes par défaut). Fin automatique, rappel visuel durant la dernière minute et pause de deux minutes avant la prochaine session. Modifier le budget ne prend effet que le lendemain.
- **Blocage intégré.** Liste fixe Reddit/Facebook, incluant les sous-domaines et plusieurs domaines associés (redd.it, fb.watch, Messenger, etc.). Contrôle de l'adresse saisie, de la navigation, des requêtes WebView et des service workers. Pas de bouton pour désactiver le blocage.
- **Sobre et agréable.** Palette ivoire, vert profond, icônes dessinées pour Sillage, sons système et retour haptique facultatifs.
- **Privé par conception.** Aucun compte, backend, télémétrie ni publicité ajoutés par Sillage. Le décompte est stocké localement. Les cookies propriétaires et le stockage des sites sont conservés pour leur fonctionnement; les cookies tiers sont refusés. Les recherches sont envoyées à Google.

## Développement / installation

Application **Java 17**, Android natif, WebView du système, SDK de compilation 35, Android 8.0 (API 26) ou supérieur. Aucun SDK tiers ni dépendance runtime applicative.

### Android Studio

1. Cloner ce dépôt et ouvrir son dossier racine dans Android Studio.
2. Installer Android SDK 35 et utiliser un JDK 17 (ou compatible avec AGP 8.7.3).
3. Synchroniser Gradle 8.9 avec le projet.
4. Sélectionner un téléphone ou émulateur, puis lancer la configuration `app`.

### En ligne de commande

Avec JDK 17, Gradle 8.9 et Android SDK 35 installés, configurer `ANDROID_HOME` ou `local.properties`, puis :

    gradle :app:assembleDebug
    adb install -r app/build/outputs/apk/debug/app-debug.apk

Aucun Gradle Wrapper binaire n'est inclus dans cette première version. Un environnement avec Gradle 8.9 peut le générer via `gradle wrapper --gradle-version 8.9`.

### CI

Le workflow GitHub Actions **Android debug** compile et analyse l'application, exécute les tests JVM et publie l'APK de débogage en artefact si le job réussit. Cet APK n'est pas une version de production signée.

## Tests

    bash tests/run.sh

Tests JVM sans dépendance Android : égalité exacte des hôtes et sous-domaines bloqués, variantes de casse, URL ambiguës, navigation normale, recherche et budget/cooldown.

À valider sur un appareil réel avant une distribution :
- Navigation HTTPS normale, saisie, clavier et position de la barre en mode portrait/paysage.
- Reddit/Facebook : saisir les URL, suivre des liens et des redirections depuis un site tiers.
- Redirections, formulaires POST, popups, sous-ressources et cas de service worker.
- Démarrer une session courte, vérifier l'avertissement visuel, la fin automatique, la pause et la persistance.
- Vérifier le décompte quand l'application est en arrière-plan ou que l'appareil change de jour.
- Accessibilité : TalkBack, grande taille de texte et navigation système.
- Configurer Sillage comme navigateur par défaut dans Android et vérifier qu'un lien externe exige une intention.

## Architecture

- `MainActivity.java` : interface, WebView, cycle de vie Android et décompte local.
- `NavigationPolicy.java` : politique de navigation HTTPS et domaines interdits.
- `FocusPolicy.java` : calculs de durée, budget et pause.
- `tests/PolicyTest.java` : tests purs Java.

Le budget couvre le temps d'usage de l'application au premier plan pendant une session. La durée maximum de la session est mesurée en temps écoulé, même en arrière-plan. Une réservation de pause est persistée au départ pour décourager le redémarrage forcé.

## Limites assumées

C'est un **MVP, pas un VPN ni un contrôle parental** : le filtrage s'applique à ce navigateur. Il ne bloque pas les apps Reddit/Facebook ni les autres navigateurs. Les proxys et miroirs hébergés sur d'autres domaines, IP directes, modifications du APK et de l'horloge ou effacement des données peuvent contourner les limites. Android WebView ne donne pas accès à la totalité des requêtes redirigées, en particulier pour les sous-ressources : la navigation principale est contrôlée à plusieurs étapes, mais le filtrage n'est pas une garantie d'absence de toute connexion réseau à ces services.
HTTP non chiffré, téléchargements, demandes de permissions caméra/micro et intents externes ne sont pas pris en charge. Les sessions ne sont pas restaurées après la destruction du processus. Pas de synchronisation, favoris ou gestion multi-onglets pour l'instant.
