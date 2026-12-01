# Telegram : correctifs à faire

Liste établie le 30/11/2026 à partir de l'audit de la source Telegram. Mis à jour le 30/11/2026 : les cases cochées sont faites dans le code (compile, tests unitaires verts) mais **pas encore vérifiées sur téléphone**. Livré dans la 0.22.1.

Décisions prises : reconnaissance 100 % automatique (plus de bouton manuel), pas de TMDB / OMDb / MAL (Jikan), chaîne AniList -> Kitsu -> TVmaze -> Wikipédia (correspondance quasi exacte seulement), seuil de ressemblance strict pour rejeter les faux positifs. Pas de commit ni de release sans demande.

Légende : [x] fait, [~] fait en partie, [ ] pas fait.

## A. Œuvres qui reviennent dans la catégorie Telegram

- [x] A1. `migrateToTelegramCategory()` (TelegramScreenModel init) réécrit les catégories de tous les favoris à chaque ouverture de la source : à faire une seule fois, avec drapeau, puis ne plus jamais toucher aux catégories.
- [x] A2. `importChannel` : sur une œuvre existante, ne plus réécrire les catégories ni remettre `favorite = true`.
- [x] A3. `updateSavedWorkEntry` force `favorite = true` (renommage, resync, reconnaissance) : retirer.
- [ ] A4. `removeGenericWorks` retire des favoris, en silence, à chaque ouverture : à restreindre ou à rendre visible.
- [ ] A5. Cas « catégorie exclusive » qui marche d'après l'utilisateur alors que le code dit le contraire : à vérifier sur le téléphone.

## B. Anime et manga séparés

- [x] B1. Liste des canaux filtrée par type (vidéo / documents), pas par « connu et non désactivé ».
- [x] B2. Désactivation d'un canal : par type, ou décider qu'elle est globale (à trancher).
- [x] B3. `TelegramAnimeSource.channels()` et `TelegramMangaSource.channels()` doivent respecter canaux sélectionnés et désactivés.
- [ ] B4. Le mode du canal (Vidéo / Document) doit réellement filtrer (aujourd'hui un fichier vidéo reste vidéo même dans un canal Document) : à trancher.
- [~] B5. Cartes de canaux : compteur d'œuvres et « Non reconnus » selon le type (aujourd'hui toujours `videoWorks` / `unknownVideo`). (partiel : compteurs par type calculés ; carte à revoir à l'écran)
- [ ] B6. Feuille « Canaux à ajouter » : texte « canaux vidéo » dans l'écran manga.
- [x] B7. `importChannel` importe toujours les animes du canal, même depuis le manga : séparer par type.
- [ ] B8. Détail d'un canal : ouvrir `MangaScreen` pour un document, importer les documents, compteur `docFiles`.
- [ ] B9. Réactiver un canal masqué depuis l'interface, et afficher son état réel dans la feuille « Canaux ».
- [ ] B10. Titres d'écran distincts anime / manga (aujourd'hui « Telegram » des deux côtés).
- [ ] B11. Masquer les canaux à 0 œuvre, jamais synchronisés ou non rejoints.

## C. Synchronisation

- [x] C1. Progression lisible : phases (connexion, messages lus, titres analysés, reconnaissance), canal i/N, estimation du temps restant.
- [x] C2. Sortir la reconnaissance de la synchro : tâche d'arrière-plan reprenable.
- [~] C3. Délai de 90 s par canal qui fait perdre tout le passage : écrire l'index par étapes. (partiel : délai de 90 s conservé, l'index n'est plus bloqué par la reconnaissance)
- [x] C4. Respecter la limite AniList (environ 90 requêtes/min, à reconfirmer) et gérer le code 429.
- [x] C5. Une erreur réseau ne doit pas compter comme « reconnue » (`matchScore = -1` est traité comme résolu).
- [ ] C6. Date et résultat de la dernière synchro visibles par canal ; notification de progression en arrière-plan.
- [ ] C7. Messages supprimés ou modifiés propagés à l'index (il ne fait que grossir).
- [x] C8. Retirer les TODO périmés du scraper ; gérer le blocage temporaire de Telegram si absent.
- [x] C9. Photo du canal (`chat.photo` TDLib) utilisée comme bannière, avec recadrage et repli.

## D. Reconnaissance automatique

- [x] D1. Chaîne : AniList -> Kitsu (animés et mangas) -> TVmaze (séries) -> Wikipédia (quasi exact).
- [x] D2. Seuil strict de ressemblance sur toutes les sources (tests : Kitsu renvoie « Kakushin » pour Confidence Queen, TVmaze « Confidence Man »).
- [x] D3. Supprimer MAL (Jikan), OMDb (clé comprise) et tous les boutons de reconnaissance manuelle.
- [~] D4. Nouvelle tentative automatique des « non reconnus », avec motif visible. (partiel : nouvelle tentative à chaque passe, motif visible via `unresolvedReason`, pas de panneau dédié)
- [x] D5. Œuvres recréées par la reconstruction locale (`resolveRemote = false`) : relancer leur reconnaissance.
- [~] D6. Cache négatif de 24 h : revoir. (partiel : durée de 24 h conservée, relancée à chaque changement de chaîne (`CHAIN_VERSION`))
- [ ] D7. Propager une reconnaissance aux autres canaux qui ont le même titre.
- [ ] D8. Gachiakuta non reconnue partout alors qu'AniList la connaît : diagnostiquer en lisant le cache de reconnaissance et l'index sur le téléphone (avec accord).

## E. Analyse des noms et regroupement

- [ ] E1. Le nom de fichier doit primer quand la légende est incohérente (aujourd'hui la légende passe en premier) ; consensus par canal.
- [ ] E2. Épisodes devenus œuvres (Confidence Queen 01 à 12) : fusion automatique des titres qui ne diffèrent que par un numéro ; trouver la cause avec de vrais noms.
- [x] E3. Noms de type identifiant (« 5nfjur9 ») : détection, repli sur la légende puis le nom du canal, sinon une entrée « À trier » par canal.
- [~] E4. Ne plus lister dans la grille les œuvres documentaires non reconnues. (partiel : les œuvres sans fiche restent dans le regroupement « À trier »)
- [ ] E5. Cas JoJo codé en dur dans le parseur : à sortir en règles de données.
- [ ] E6. Tests sur de vrais noms de fichiers des canaux de l'utilisateur.

## F. Organisation

- [~] F1. Panneau « pourquoi non reconnu » (titre envoyé, candidats, scores, dernière tentative). (partiel : motif affiché, pas de panneau détaillé)
- [ ] F2. Suggestions de fusion automatiques.
- [ ] F3. Règles persistantes par canal (tout le canal = une œuvre, ignorer les légendes, titre = nom de fichier).
- [ ] F4. Historique des corrections avec annulation.

## G. Interface

- [x] G1. « Partager » : bouton vide, à retirer ou à définir.
- [ ] G2. Un seul écran de sélection des canaux (aujourd'hui deux : puces Vidéo/Document et feuille avec switch).
- [ ] G3. Supprimer le code mort `TelegramTab.kt` et `TelegramScreen.kt` (1414 lignes).
- [ ] G4. « ‹ Retour » et « › » en texte : vraies icônes. Icônes des onglets Œuvres (cœur) et Canaux (NewReleases) à revoir.
- [ ] G5. Cartes de canaux : états visibles (synchro en cours, désactivé, non rejoint, date), bannière.
- [ ] G6. Image de repli distincte pour une couverture manquante.
- [ ] G7. Menu d'un canal : séparer les actions destructrices, expliquer « Masquer » vs désactiver vs « Retirer ».
- [ ] G8. Messages d'import précis (ce qui est ajouté, déplacé, ignoré).
- [ ] G9. « Nettoyer les fichiers suspects » : aperçu avant suppression.
- [ ] G10. Chaînes d'interface : tout passer par les ressources (mélange avec du texte en dur).
- [ ] G11. Découper `TelegramScreenModel` (1819 lignes) et `TelegramSourceScreen` (2053 lignes) ; unifier les trois notions d'« œuvre » ; sortir les réparations de l'`init`.
- [ ] G12. Bibliothèque manga : vérifier que la bannière de la collection Telegram est bien posée (seule la bibliothèque anime l'assure).

## Hors Telegram, en attente

- [ ] Bascule automatique d'hébergeur pour les téléchargements : écrite dans `AnimeDownloader.kt`, compile, non testée, non commitée.
- [ ] Testeur : « problème lors de l'analyse du package » à l'installation de la 0.22.0, cause inconnue (marque, version d'Android, façon de télécharger à demander).
- [ ] Page bibliothèque d'un ami (Moun) à vérifier avec les deux comptes en 0.22.0.
- [ ] Sauvegarde des clés Matrix / clé de récupération : décision en attente.
- [ ] « Ouvrir un lien d'hébergeur » avec extracteurs : pas tranché.
- [ ] Retrait éventuel du filtre +18 dans la liste d'installation des extensions.
- [ ] Test de `enableShareHistoryOnInvite` pour les salons de discussion.
- [ ] Affichage des histoires musicales : problème non diagnostiqué.
