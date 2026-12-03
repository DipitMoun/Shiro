# Shiro AI gateway

Cloudflare Worker qui aide Shiro à reconnaître les œuvres trouvées dans les canaux Telegram.

```
Shiro (titre brut + candidats AniList) -> POST /v1/match -> ce worker
    -> cache partagé (D1) -> NVIDIA -> Workers AI -> réponse { match, aliases, confidence }
```

Le modèle choisit seulement parmi les identifiants AniList envoyés par l'appli, ou répond
« aucun ». Il ne crée jamais de fiche. Les « aliases » sont les titres officiels qu'il
connaît : l'appli s'en sert pour relancer une recherche AniList.

Passent par ce worker : les titres d'œuvres, les titres AniList et, pour `/v1/announce`, le
texte des images d'annonce des canaux, sans liens ni @mentions (retirés par l'appli). Ni
compte, ni fichier, ni message privé.

`POST /v1/announce` : `{ "captions": [...] }` (20 au plus) → une lecture par légende
`{ a, t, al, ok }` : annonce ou non, titre exact (doit figurer dans la légende), autres titres.
Chaque légende est mise en cache à part dans D1.

## Déploiement

```sh
cd ai-gateway
npx wrangler login
npx wrangler d1 create shiro-ai          # puis coller le database_id dans wrangler.toml
npx wrangler secret put NVIDIA_API_KEY   # coller la clé build.nvidia.com
npx wrangler deploy
```

La clé NVIDIA ne doit jamais être commitée ni mise dans l'appli.

## Vérifier

`GET https://shiro-ai.dipitmoun.workers.dev/` répond `shiro ai gateway`.
