# Refonte des salons Matrix (0.22.0) : décisions

État : discussion, rien n'est codé. Ce fichier garde ce qui a été décidé avec Kevin (28/11/2026) et
ce qui reste ouvert. Il remplace, une fois réalisé, la règle de `PHASE-0-SPEC.md` §4.1 (un salon par
couple auteur/œuvre, un fil par épisode).

## Aujourd'hui

- Un salon chiffré par couple (auteur, œuvre), un fil Matrix par épisode (`RoomIdentity.kt`).
- Un salon d'activité par utilisateur (`shiro:activity:<mxid>`) et un salon de stories
  (`shiro:story:<mxid>`).
- Salons chiffrés, historique en visibilité « partagée » (`RustMatrixRoomTransport`).
- Le SDK utilisé (`sdk-android:26.10.23`) sait lister les fils d'un salon (`Room.threadListService()`) et
  gérer l'abonnement par fil (`setThreadSubscription`). Aucune API de partage d'historique n'est
  visible : à vérifier par un essai.

## Décidé

1. **Un salon global par utilisateur**, avec tous ses amis dedans. Il sert à échanger vite : un ami n'a
   pas besoin d'avoir l'œuvre dans sa bibliothèque. Ce n'est pas une conversation privée, c'est
   « tout ce qui me concerne au même endroit ».
2. **Les salons de stories et d'activité restent séparés.** On y ajoute un **salon bibliothèque**.
3. **Salon bibliothèque** : pour chaque œuvre, tout le nécessaire pour la retrouver exactement
   (identifiants, extension, sources, multi-source ou non). C'est ce qui rend les mentions fiables.
   Tout est partagé par défaut ; l'utilisateur peut retirer ce qu'il veut de la vue de tous
   (par œuvre), en plus de l'interrupteur global « Partager mon activité » qui existe déjà.
4. **Un fil par œuvre** dans le salon global (les fils Matrix ne s'emboîtent pas : plus de fil par
   épisode).
5. **Seul le propriétaire crée un fil, dans son propre salon.** Un ami ne peut pas créer de fil chez un
   autre : il peut écrire dans la discussion générale et répondre dans les fils existants. Le fil
   naît à la demande, quand le propriétaire écrit depuis une œuvre : pas de carte ni de fil pour
   chaque œuvre de la bibliothèque, donc rien en masse lors d'un import. La règle doit être tenue par le
   serveur, pas seulement par l'interface : le message racine d'un fil est un événement de type
   personnalisé (`org.shiro.thread`) réservé au propriétaire dans les niveaux de droits du salon
   (`events` à 100, comme `org.shiro.room` aujourd'hui) ; les amis répondent avec des messages
   ordinaires rattachés à ce fil. Le SDK a `Room.sendRaw` pour l'envoyer.
6. **Affichage** : un bandeau de couvertures en haut du salon (badge de non lus, appui = fil en plein
   écran) **et** une carte avec la cover dans la discussion à la création du fil.
7. **Spoilers** : tout message d'un fil d'œuvre porte **obligatoirement** le numéro de l'épisode (ou du
   chapitre) dont il parle, sinon « à la 12e minute » ne veut rien dire. Il peut y ajouter un repère
   (minute, page). Un message dont l'épisode est au-delà de ce que le lecteur a vu est flouté jusqu'à ce
   qu'il le touche. La discussion générale du salon n'a pas cette obligation.
8. **Chiffrement** : salons chiffrés. On essaie d'abord le partage de l'historique à l'invitation, pour
   qu'un nouvel ami voie ce qui s'est dit avant lui. Repli si le SDK ne le permet pas : il voit à
   partir de son arrivée.
9. **Mentions d'œuvre** (`#`, pastille avec mini-cover, ouvre la bonne source grâce au salon
   bibliothèque), dans : la discussion et les fils, le statut, la légende des stories, l'activité.
10. **Migration** : on repart de zéro. L'app quitte les anciens salons par œuvre à la mise à jour ; on
    ne garde pas l'ancien code de lecture.
11. **Salon bibliothèque séparé** de l'activité (4 salons par utilisateur : global, bibliothèque,
    activité, stories). L'activité est un flux qui notifie ; la bibliothèque est un état permanent,
    une entrée par œuvre, que l'on peut modifier ou retirer sans toucher à l'historique d'activité.
12. **Covers sans adresse web** (locale, Telegram) : une miniature d'environ 300 px est envoyée dans le
    salon bibliothèque (non chiffré, voir ci-dessous). Les covers avec adresse web gardent l'adresse.
13. **Un ami sans l'œuvre peut écrire dans le fil.** Le fil lui montre la cover et le titre, et
    propose « Ajouter à ma bibliothèque » : grâce au salon bibliothèque (identifiants, extension,
    sources), l'app retrouve la bonne œuvre toute seule, comme pour « Voir l'œuvre » aujourd'hui.
14. **Sujet sur une œuvre sans fil** : un ami n'en crée pas ; il en parle dans la discussion générale
    avec une mention d'œuvre (`#`), qui s'ouvre sur la bonne source.
15. **Notifications** : salon global, tous les messages ; fils d'œuvre, abonnement automatique
    (tu y as écrit, on t'y mentionne, ou c'est ton œuvre) ; sourdine possible par fil.

## Ouvert

- Rien pour l'instant. Voir « Décidé » 13 et 14.

## Premier jalon : essais avant de construire

Deux essais, avant tout le reste, sur deux comptes de test :
1. **Partage d'historique** : un salon chiffré, un second compte invité après coup lit-il les anciens
   messages ? Le résultat décide du chiffrement du salon global.
   - *Lu dans le SDK (28/11/2026)* : la bibliothèque native contient le partage de clés d'historique
     (`m.room_key_bundle`, MSC4268) et `ClientBuilder.enableShareHistoryOnInvite(boolean)` est exposé
     côté Kotlin. L'app ne l'appelle pas (`RustMatrixClientFactory.create`). Il reste à l'activer dans un
     essai à deux comptes pour voir si l'invité lit l'historique.
   - *À savoir avant de l'activer pour de bon* : l'option est globale au client. Elle transmettrait
     l'historique à tout invité futur des salons de l'utilisateur dont la visibilité est « partagée »
     (global, bibliothèque, activité), pas seulement du salon global. À trancher.
2. **Fil sur un type d'événement personnalisé** : un fil dont la racine est `org.shiro.thread` (droits
   à 100) apparaît-il dans `threadListService()` et dans la timeline du fil, et un ami peut-il y répondre ?

## Réalisé dans la 0.22.0 (28/11/2026) et écarts avec ce qui précède

Tout est codé et compile ; les tests unitaires passent (dont les codecs, les mentions, la règle de flou, les
relations de fil). **Rien n'a été essayé avec deux comptes réels** : le comportement sur Matrix (création des
salons, partage d'historique, lecture des fils) reste à vérifier sur téléphone.

Écarts :
- **Racine d'un fil** : c'est un message ordinaire (`m.room.message`) portant le marqueur `org.shiro.thread`
  et dont le corps est `Fil · <titre> · <id de l'œuvre>`, pas un événement de type personnalisé réservé par
  les niveaux de droits. La règle « seul le propriétaire crée un fil » est donc tenue **par les lecteurs** :
  une racine postée par quelqu'un d'autre que le propriétaire du salon est ignorée. Raison : la lecture des
  fils sur une racine personnalisée n'était pas fiable dans ce SDK (voir le commentaire de
  `RustThreadTimelineSource`), alors que les messages ordinaires marchent. À reprendre si on veut la garantie
  côté serveur.
- **Messages d'un fil** : envoyés à la main en événements bruts avec la relation `m.thread` (comme l'activité,
  les stories et la bibliothèque), pas par une timeline en focus fil. Pas d'écho local : le message apparaît
  dans une bulle « en cours » puis est remplacé quand le salon le renvoie.
- **Images** : seulement dans la discussion du salon, pas dans un fil.
- **Ami qui cite un message dans un fil** : la citation n'est pas gardée (un message d'un fil porte le numéro
  d'épisode, ce qui passe par l'envoi brut).
- **Miniatures de covers locales** : non faites. Une œuvre sans adresse web n'a pas de cover dans la
  bibliothèque partagée (bloc uni).
- **Partage d'historique** : `enableShareHistoryOnInvite(true)` est activé pour tout le client (voir plus haut
  la réserve sur les autres salons à historique partagé).
- **Anciens salons** : quittés une fois, après la création du salon global, et les liens locaux effacés.

## Résultat de l’essai du 30/11/2026

Un appareil arrivé après l’envoi ne lit pas l’historique d’un salon chiffré : le serveur renvoyait 73 messages chiffrés de Moun,
le SDK n’en affichait aucun (pas même comme illisibles) et la page bibliothèque restait vide. Le salon bibliothèque est donc
**non chiffré** (sujet `shiro:library2:`, sur invitation, lecture seule pour les amis). Les anciens salons `shiro:library:` sont
quittés une fois. Le partage d’historique à l’invitation reste à essayer pour les salons de discussion, qui restent chiffrés.
