# Studio2 Sync Server

Server Docker minimale per sincronizzare i backup ZIP di Studio2 tra più dispositivi.
L'app resta **offline-first**: i dati vivono sempre nel database locale; il server conserva
l'ultimo backup caricato e viene contattato solo quando premi **Invia al server** o
**Scarica dal server** in *Impostazioni → Backup*.

## Avvio rapido

```bash
cd server
cp .env.example .env
# Sostituisci SYNC_TOKEN con un token lungo e casuale:
# openssl rand -hex 32
docker compose up -d --build
```

Verifica:

```bash
curl http://localhost:8080/health
# {"status":"ok"}
```

Carica un backup di prova:

```bash
curl -X POST \
  -H "Authorization: Bearer $SYNC_TOKEN" \
  -H "Content-Type: application/zip" \
  --data-binary @studio2-backup.zip \
  http://localhost:8080/api/v1/backup
```

Scaricalo:

```bash
curl -H "Authorization: Bearer $SYNC_TOKEN" \
  -o studio2-backup.zip \
  http://localhost:8080/api/v1/backup
```

## API

| Metodo | Endpoint | Descrizione |
|---|---|---|
| GET | `/health` | Controllo stato, senza autenticazione |
| GET | `/api/v1/backup/meta` | Metadati dell'ultimo backup (`exists`, `updatedAt`, `sizeBytes`, `sha256`) |
| POST | `/api/v1/backup` | Carica il backup ZIP (`application/zip`) |
| GET | `/api/v1/backup` | Scarica l'ultimo backup ZIP |

Tutte le API `/api/v1/*` richiedono `Authorization: Bearer <SYNC_TOKEN>`.
Il backup include PDF, storico di studio, flashcard, impostazioni e **chiavi API in chiaro**:
usa HTTPS o una VPN/rete locale fidata.

## Dati e configurazione

- Volume Docker `studio-sync-data` montato su `/data` (contiene `backup.zip` e `meta.json`).
- `SYNC_TOKEN` (obbligatorio): token condiviso con l'app.
- `MAX_BACKUP_MB` (default `512`): dimensione massima del backup.
- `PORT` (default `8080`): porta sull'host.

Per esporlo su Internet metti il container dietro un reverse proxy con TLS
(Caddy, Traefik, Nginx) e imposta nell'app un URL `https://...`.
In alternativa, sulla LAN puoi usare `http://IP-del-server:8080`.
