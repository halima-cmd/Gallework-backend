# Déploiement : Supabase (base + PDF) et Render (serveur)

Supabase héberge la base PostgreSQL et les PDF (Storage). Render fait tourner le serveur Spring Boot,
construit depuis ce dépôt avec le `Dockerfile`.

## 1. Supabase

1. Créer un projet sur https://supabase.com (région proche : Europe, ex. Frankfurt). Noter le **mot de passe de la base**.
2. **Connexion à la base** : bouton *Connect* > *Session pooler* (compatible IPv4, nécessaire pour Render).
   L'adresse ressemble à `postgresql://postgres.<ref>:[MOT-DE-PASSE]@aws-0-<region>.pooler.supabase.com:5432/postgres`.
   En déduire :
   - `DB_URL` = `jdbc:postgresql://aws-0-<region>.pooler.supabase.com:5432/postgres?sslmode=require`
   - `DB_USERNAME` = `postgres.<ref>`
   - `DB_PASSWORD` = le mot de passe de la base
3. **Clés** : *Project Settings* > *API Keys*.
   - `SUPABASE_URL` = `https://<ref>.supabase.co`
   - `SUPABASE_SERVICE_KEY` = la clé **secrète** (`sb_secret_…` ou l'ancienne `service_role`). Elle donne tous les droits :
     uniquement dans Render, jamais dans le front ni dans git.
4. Rien d'autre à créer : les tables sont créées au premier démarrage, les formations du catalogue importées,
   et le bucket privé `documents` (PDF) est créé automatiquement.

## 2. Render

1. https://render.com > *New* > *Blueprint* > choisir le dépôt `Gallework-backend` (lit `render.yaml`, branche `main`).
2. Renseigner les valeurs demandées :
   - `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SUPABASE_URL`, `SUPABASE_SERVICE_KEY` (étape 1)
   - `CORS_ALLOWED_ORIGINS` et `FRONT_URL` sont déjà fixés dans `render.yaml` : `https://gallework-sports.com` (front sur Netlify)
   - `ADMIN_EMAIL` / `ADMIN_PASSWORD` : premier compte administrateur (créé au démarrage s'il n'existe pas)
   - `MAIL_USERNAME`, `MAIL_PASSWORD` (mot de passe d'application Gmail), `MAIL_FROM`
   - `JWT_SECRET` est généré automatiquement par Render.
3. Le premier déploiement construit l'image (quelques minutes). L'API est ensuite sur `https://gallework-backend.onrender.com`.
   Vérification : `https://gallework-backend.onrender.com/api/formations` doit renvoyer la liste des formations.
4. Côté front (Netlify) : *Site configuration* > *Environment variables* > `VITE_API_URL` = l'URL Render
   (ex. `https://gallework-backend.onrender.com`, sans `/` final), puis *Deploys* > *Trigger deploy*.

Chaque push sur `main` redéploie automatiquement.

## Limites de l'offre gratuite de Render

- Mise en veille après 15 min sans requête ; au réveil, le serveur redémarre.
- Puissance très faible (0,1 CPU) : démarrage mesuré à **environ 4 minutes** (contre ~1 min 15 avec l'offre Starter, 0,5 CPU).
  Pour un usage réel (apprenants, séances en direct), prendre l'offre Starter.
- Pendant la veille, les rappels de séance par email ne partent pas (la tâche planifiée tourne dans le serveur).

## Tester l'image en local

```bash
docker build -t gallework-backend .
docker run --rm -p 8080:8080 --env-file .env \
  -e DB_URL=jdbc:postgresql://host.docker.internal:5433/gallework gallework-backend
```
