# Studio v2 — Android

App Android nativa per studiare PDF con recupero attivo, valutazioni AI, flashcard, esame orale simulato e insegnante socratico. È il porting Android di Studio v2: single-user, offline-first; il backup e la sincronizzazione verso Google Drive o un server self-hosted sono opzionali.

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4)

APK debug: [Release v0.2.0](https://github.com/timothymisso/studio/releases/tag/v0.2.0) — build non firmata per test.

APK firmato: [Release GitHub](https://github.com/timothymisso/studio/releases/latest).

## Funzionalità

- **PDF**: importazione con SAF, copia nello storage interno (`filesDir/pdfs/`), estrazione del testo per pagina con `PDFium`, pagine compresse in Room e cancellazione a cascata di tutti i dati collegati.
- **Guida di studio**: heatmap delle pagine, capitoli, sessioni, punteggi, punti deboli aggregati e deduplicati con possibilità di segnarli come risolti.
- **Ripeti a memoria**: risposta scritta o dettata, scelta dell’intervallo di pagine, correzione della trascrizione, valutazione AI 0-100 con punti corretti, mancanti, imprecisi, discordanze e suggerimenti.
- **Flashcard**: generazione dai punti deboli, risposta scritta, verifica automatica, tentativi salvati e ascolto della risposta con TTS.
- **Esame orale simulato**: PDF, capitolo o intervallo di pagine, durata 10-30 minuti, punti deboli inclusi, conversazione testuale o vocale, timer, valutazione finale in centesimi e trentesimi.
- **Insegnante socratico**: sessione testuale o vocale, materiale e capitolo selezionabili, citazioni dal testo, prompt personalizzabile, valutazione finale.
- **Voce**: dettatura con Groq Whisper (`whisper-large-v3` o `whisper-large-v3-turbo`) oppure completamente locale con Whisper Base, Small o Turbo su NPU; anteprima durante la dettatura, stop automatico alla pausa nelle conversazioni vocali, TTS gTTS e velocità regolabile.
- **Impostazioni**: provider AI multipli (Gemini, DeepSeek, OpenAI o endpoint compatibile OpenAI), più chiavi API per provider con rotazione e cooldown, tema, prompt personalizzati, backup ZIP locale con importazione dei precedenti JSON, backup su Google Drive/cartella cloud tramite selettore Android e sincronizzazione manuale con un server self-hosted.

## Stack

| Componente | Tecnologia |
|---|---|
| Linguaggio | Kotlin 2.0.21 |
| UI | Jetpack Compose + Material 3 |
| Architettura | Activity unica, `AppViewModel`, repository, coroutine e `StateFlow` |
| Database | Room 2.6.1, database `studio2.db` |
| Networking | OkHttp 4.12.0 + kotlinx.serialization |
| PDF | `PDFium` 1.0.29 |
| Audio | Media3/ExoPlayer 1.5.1, gTTS, Groq Whisper, Whisper locale |
| Whisper locale | whisper.cpp 1.8.2 via NDK/JNI + ONNX Runtime 1.30.0 + Qualcomm QNN 2.9.0/2.53.0 |
| Sicurezza | Android Keystore + AES-GCM |
| Backup cloud / sync | Android SAF (Google Drive o altro provider cloud), server Python 3 self-hosted in Docker |
| Build | AGP 8.10.1, Gradle 8.14.2, JDK 17 |

L’app supporta Android 8.0+ (`minSdk 26`) e compila con `compileSdk`/`targetSdk` 35. Le funzioni AI e audio online richiedono Internet; la trascrizione locale funziona offline dopo il download del modello. È inclusa solo l’ABI `arm64-v8a`.

## Architettura

```mermaid
flowchart TD
    UI["Compose · 4 tab"] --> VM["AppViewModel"]
    VM --> REPOS["Repository & Room"]
    VM --> AI["AiClient"]
    VM --> AUDIO["Dictation · Groq · Whisper locale · gTTS"]
    VM --> CLOUD["CloudBackupRepository"]
    REPOS --> PDF["PDF in filesDir"]
    CLOUD --> DRIVE["Google Drive / cartella SAF"]
    CLOUD --> SERVER["Server sync self-hosted · Docker"]
    AI --> GEMINI["Gemini REST"]
    AI --> OPENAI["OpenAI-compatible API"]
    AUDIO --> GROQ["Groq Whisper"]
    AUDIO --> LOCAL["CPU whisper.cpp / NPU QNN"]
    AUDIO --> GTTS["Google Translate TTS"]
```

- `AppContainer` esegue la dependency injection manuale e crea un unico `AppViewModel` condiviso tra le schermate.
- `AiClient` usa Gemini REST se l’endpoint contiene `googleapis`/`google`, altrimenti `/chat/completions`. Le chiamate provano fino a 3 volte ruotando le API key; una chiave in quota/rate-limit viene messa in cooldown per 60 secondi.
- `CloudBackupRepository` riusa il formato ZIP di `BackupRepository` per il backup manuale su una cartella Google Drive (selettore SAF) o su un server personale. L’app non esegue sincronizzazioni in background e non modifica il database locale finché l’utente non conferma un ripristino.
- Le operazioni pesanti (parsing PDF, download dei modelli, chiamate di rete) girano in coroutine su `Dispatchers.IO`. Il parsing PDF sopravvive alla navigazione tramite `AppContainer.appScope`.
- La trascrizione passa da `Dictation`: registra PCM 16 kHz mono, produce un’anteprima opzionale e consegna il testo finale a Groq o a `LocalWhisper`. Il contesto del PDF viene passato come prompt; `SttFilters` e `SttCorrection` ripuliscono e correggono i termini tecnici.
- `ReferenceGrounding` è una correzione locale e deterministica usata in “Ripeti a memoria”: sostituisce solo parole assenti dal riferimento e molto simili a un termine del PDF, lasciando i casi ambigui alla correzione AI.

## Struttura del progetto

```text
app/src/main/
├── AndroidManifest.xml
├── assets/whisper/          # mel filterbank, tokenizer multilingual, wrapper ONNX
├── cpp/                     # bridge JNI per whisper.cpp (studio_whisper)
├── java/it/studio2/
│   ├── ai/                  # AiClient, prompt, valutazioni, chat, correzione STT
│   ├── audio/               # registratore, Dictation, Whispers, gTTS, TTS, filtri
│   ├── data/                # repository, backup, cifratura
│   │   └── db/              # entità Room, DAO, database, codec pagine
│   ├── net/                 # client OkHttp condiviso
│   ├── pdf/                 # estrazione testo con PDFium
│   ├── ui/                  # schermate Compose, ViewModel, tema, componenti
│   └── util/                # similarità testuale
└── res/
app/src/androidTest/         # test strumentati (Whisper locale, SpeechPause, download)
server/                      # server Docker opzionale per la sincronizzazione
├── app.py                   # API HTTP in Python (solo standard library)
├── Dockerfile
├── docker-compose.yml
└── README.md
```

## Requisiti e build

Servono JDK 17, Android SDK Platform 35, NDK 27.2.12479018 e CMake 3.22.1. Il wrapper Gradle scarica Gradle 8.14.2; alla prima compilazione CMake scarica whisper.cpp 1.8.2 e ne verifica il digest SHA-256.

```bash
git clone https://github.com/timothymisso/studio.git
cd studio
./gradlew assembleDebug
```

APK di debug: `app/build/outputs/apk/debug/app-debug.apk`.

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Build release

```bash
./gradlew assembleRelease
```

La build release attiva R8 e il resource shrinking. Senza una configurazione di firma viene prodotto l’APK non firmato `app/build/outputs/apk/release/app-release-unsigned.apk`: per installarlo o distribuirlo va firmato con una keystore personale (es. `apksigner`). Non committare `local.properties`, keystore o password. Le regole R8 sono in `app/proguard-rules.pro`.

## Configurazione

1. **Provider AI**: in Impostazioni → Provider AI aggiungi Gemini, DeepSeek, OpenAI o un endpoint compatibile OpenAI. Indica endpoint, modello e una o più API key; rendi attivo il provider.
2. **Dettatura online**: inserisci la chiave Groq in Impostazioni → Dettatura in italiano e scegli il modello (Auto, Turbo o Large v3). In modalità Auto l’app usa Turbo quando c’è testo di contesto, altrimenti Large v3.
3. **Dettatura locale**: attiva «Usa Whisper sul telefono» nella sezione Trascrizione locale, scegli il modello e scaricalo una volta.
4. **Audio e prompt**: regola velocità TTS (default 1.2×), soglia di fine parlato e prompt di esame/insegnante.
5. **Primo utilizzo**: importa un PDF, apri la guida, svolgi una sessione di “Ripeti a memoria” e genera flashcard o un esame.
6. **Backup online**: in Impostazioni → Backup scegli una cartella Google Drive dal selettore Android per il backup manuale, oppure inserisci URL e token del server di sincronizzazione.

## Backup cloud e sincronizzazione

L’app resta **offline-first**: il database Room e i PDF locali sono la fonte di verità. Il backup cloud e la sincronizzazione sono azioni manuali avviate da Impostazioni → Backup; nessuna operazione gira in background e nessun dato locale viene sostituito senza una conferma esplicita.

### Google Drive / cartella cloud

- **Scegli cartella Google Drive** apre il selettore di cartelle Android (`OpenDocumentTree`). Seleziona una cartella del tuo Google Drive (o di un altro provider cloud supportato dal selettore).
- **Backup** crea `studio2-backup-AAAAMMGG-HHMMSS.zip` nella cartella scelta e conserva gli ultimi 5 backup.
- **Ripristina** usa il backup più recente presente nella cartella e chiede conferma prima di sostituire tutti i dati locali.
- Non serve configurare OAuth, client ID o un backend: l’accesso alla cartella è gestito dal sistema Android e il permesso viene mantenuto tra i riavvii.

### Server self-hosted

Il server incluso in `server/` è un container Docker minimale (Python 3, solo standard library) che conserva l’ultimo backup caricato con il token configurato.

```bash
cd server
cp .env.example .env
# Inserisci un token lungo in .env, per esempio: openssl rand -hex 32
docker compose up -d --build
```

Endpoint:

| Metodo | Endpoint | Descrizione |
|---|---|---|
| GET | `/health` | Controllo stato, senza autenticazione |
| GET | `/api/v1/backup/meta` | Metadati dell’ultimo backup |
| POST | `/api/v1/backup` | Carica un backup ZIP |
| GET | `/api/v1/backup` | Scarica l’ultimo backup ZIP |

Tutte le API `/api/v1/*` richiedono `Authorization: Bearer <SYNC_TOKEN>`. Nell’app inserisci l’URL del server (per esempio `http://192.168.1.50:8080` in rete locale oppure `https://sync.tuodominio.it` dietro un reverse proxy TLS) e il token; poi usa **Invia al server** o **Scarica dal server**. Per l’uso su Internet metti il container dietro un reverse proxy con HTTPS: il backup contiene PDF, storico e **API key in chiaro**. Dettagli e configurazione completa in [`server/README.md`](server/README.md).

## Trascrizione locale

In Impostazioni → Trascrizione locale (sperimentale) puoi attivare Whisper sul telefono. Puoi tenere più modelli scaricati e scegliere quello attivo in qualsiasi momento; l’eliminazione agisce solo sul modello selezionato.

| Modello | Motore | Download | Dati installati | Uso |
|---|---|---|---|---|
| **Base** | CPU (whisper.cpp, ARM64) | ~60 MB | `filesDir/whisper_base/` | Veloce, adatto alle anteprime |
| **Small** | CPU (whisper.cpp, ARM64) | ~190 MB | `filesDir/whisper_small/` | Più preciso sui termini tecnici; consigliato sulla maggior parte dei telefoni |
| **Turbo** | NPU Qualcomm (ONNX Runtime + QNN) | ~825 MB | `filesDir/whisper_model/` | Whisper large-v3-turbo, consigliato su Snapdragon 8 Elite |

- I modelli CPU vengono scaricati da Hugging Face (`ggml-base-q5_1.bin`, `ggml-small-q5_1.bin`) e verificati con dimensione esatta e SHA-256 prima dell’installazione.
- **Turbo** è il pacchetto ufficiale Qualcomm AI Hub Models (precompiled QNN ONNX, w8a16, Snapdragon 8 Elite / Galaxy), non incluso nell’APK. Vengono estratti solo `encoder.bin` e `decoder.bin`; i wrapper `.onnx` con I/O float sono in `assets/whisper/model/` e sostituiscono quelli originali, che espongono I/O quantizzati `uint16` non gestiti dall’API Java di ONNX Runtime. I nodi QuantizeLinear/DequantizeLinear e i `.bin` restano Qualcomm.
- Requisiti Turbo: Snapdragon 8 Elite (testato su Galaxy S25 Ultra, HTP v79) e Android 8.1+ (API 27) per il plugin QNN; l’app esclude dal pacchetto i backend QNN non necessari. Su dispositivi non supportati il download può riuscire ma l’inferenza fallisce con un messaggio leggibile.
- Modello consigliato: Turbo se il SoC è `SM8750`, altrimenti Small.
- La trascrizione locale è serializzata e supporta audio oltre 30 secondi: per Turbo l’audio viene diviso in blocchi concatenati, per CPU whisper.cpp gestisce la finestra completa. Le anteprime usano una decodifica più economica (blocco singolo senza timestamp).
- La dettatura funziona offline; la correzione AI dei termini tecnici richiede comunque un provider configurato. Se non vuoi inviare l’audio a Groq, tieni attivo «Usa Whisper sul telefono».

## Dettatura e conversazione vocale

- Il registratore lavora a 16 kHz PCM16 mono in blocchi da 50 ms. La soglia di fine parlato è configurabile (default 120, con preset per voce bassa a 60).
- «Anteprima durante la dettatura» mostra una bozza mentre parli; allo stop viene trascritto tutto l’audio. I testi provvisori possono includere più richieste online con Groq o più decodifiche locali.
- In Esame e Insegnante, in modalità vocale, `SpeechPause` rileva la fine della frase dopo circa 1,4 s di silenzio e invia automaticamente la risposta. `Dictation` supporta sia l’anteprima sia lo stop automatico.
- La correzione dei termini tecnici (`SttCorrection`) propone sostituzioni di 1-3 parole solo se validate contro il testo di riferimento (non modifica numeri, negazioni, direzioni o dettagli anatomici plausibili). In Studio la correzione locale `ReferenceGrounding` viene applicata prima della revisione AI; in Esame/Insegnante le sostituzioni locali non vengono applicate.
- Il TTS usa gTTS (endpoint non ufficiale di Google Translate) con chunk da 190 caratteri e riproduzione MP3 tramite Media3. La velocità viene applicata in riproduzione.

## Dati, backup e privacy

- I PDF sono copiati in `filesDir/pdfs/`; il database Room è `studio2.db` (versione 4). Lo storico è associato all’ID del PDF. Per gli omonimi già presenti, la migrazione conserva una copia indipendente dello storico condiviso per ciascun documento.
- Le tabelle Room coprono PDF, sessioni, capitoli, intervalli studiati, provider, flashcard, tentativi delle flashcard, concetti risolti e impostazioni. Il cooldown delle chiavi è temporaneo e resta in memoria.
- Le API key dei provider e la chiave Groq sono cifrate con AES-GCM usando una chiave dell’Android Keystore (`studio2_secret_v1`).
- Il backup ZIP contiene un manifest JSON e i PDF separati, scritti in streaming. Include le **API key in chiaro**. Il ripristino accetta anche i vecchi JSON, prepara i file prima della transazione Room e sostituisce tutti i dati locali.
- Il backup su Google Drive e sul server include le stesse informazioni del backup locale, comprese le API key in chiaro. Il token del server è cifrato sul dispositivo con `SecretCipher`; il traffico HTTP in chiaro è consentito per server in rete locale, ma per Internet è consigliato HTTPS.
- La sincronizzazione è manuale e senza merge: l’invio sostituisce il backup sul server, mentre il download sostituisce tutti i dati locali dopo la conferma dell’utente.
- Il provider AI scelto riceve il testo dei PDF e le risposte. Con Groq, l’audio della dettatura viene inviato al servizio. Con Whisper locale l’audio resta sul telefono. gTTS riceve il testo da leggere. Non ci sono analytics né backend gestiti dall’app; il backup cloud e il server di sincronizzazione sono opzionali e usano infrastruttura scelta dall’utente.

## Test

I test strumentati sono in `app/src/androidTest/`:

- `PdfHistoryTest` verifica migrazione da Room v3, omonimi, ripristino ZIP e JSON e rollback in caso di errore.

- `SpeechPauseTest`: verifica la logica di fine parlato.
- `LocalWhisperTest`: trascrizione JFK, audio lungo (>30 s), campione italiano con contesto PDF, Base/Small CPU e annullamento di un’anteprima CPU. I test usano i modelli già installati e si saltano se il modello richiesto non è presente.
- `DownloadCpuTest`: scarica e cancella Whisper Base in una cartella temporanea; parte solo con l’argomento di strumentazione `downloadBase=true`.

```bash
./gradlew connectedDebugAndroidTest
./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.downloadBase=true
```

I test JVM si eseguono con `./gradlew testDebugUnitTest`. Verificano la rotazione delle chiavi, la cancellazione HTTP e la gestione dei WAV malformati. GitHub Actions esegue questi test e compila la versione debug.

## Limiti attuali

- Le funzioni AI di studio, Groq e gTTS richiedono una connessione. La dettatura locale funziona offline dopo il download del modello, ma la correzione AI non è offline.
- I PDF scansionati senza testo non sono supportati (nessun OCR).
- gTTS è un endpoint non ufficiale e può smettere di funzionare.
- Il backup automatico Android comprende il database e i PDF. Su un nuovo dispositivo occorre reinserire le chiavi API e riscaricare i modelli Whisper.
- La sincronizzazione tra dispositivi è manuale e senza risoluzione automatica dei conflitti: il ripristino sostituisce tutti i dati locali.
- La build release non è configurata nel progetto (l’APK firmato viene preparato separatamente); le build debug pubblicate sono disponibili nelle release GitHub.
- Il tema usa stringhe e colori hardcoded; non ci sono risorse `values-night` né localizzazione.
- I test strumentati richiedono un device/emulatore e i modelli Whisper installati dove previsto.

## Problemi comuni

- **Nessuna chiave AI**: verifica che il provider sia configurato e selezionato in Impostazioni → Provider AI.
- **HTTP 429/quota**: aggiungi un’altra API key o attendi la fine del cooldown; le chiamate ruotano automaticamente le chiavi.
- **Microfono**: controlla il permesso `RECORD_AUDIO`; con la dettatura locale verifica che il modello selezionato sia scaricato.
- **Whisper locale non parte**: controlla lo spazio libero e riscarica il modello. Turbo richiede uno Snapdragon 8 Elite con QNN; sugli altri dispositivi usa Base o Small.
- **Testo non disponibile**: il PDF potrebbe essere una scansione o l’intervallo di pagine non essere valido.
- **Flashcard assenti**: servono punti deboli generati da una sessione di recall.
- **Backup Drive/server non parte**: verifica che la cartella scelta sia ancora accessibile oppure che URL e token del server siano corretti; con HTTP 401 controlla `SYNC_TOKEN`.

## Licenza

Nessuna licenza è stata ancora scelta; il repository non contiene un file `LICENSE`.
