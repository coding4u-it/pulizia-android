# Pulizia Android

**Versione 2.1**

Porting nativo Android/Kotlin dell'applicazione Ubuntu **Pulizia**.

## Tecnologie

- Kotlin
- Jetpack Compose
- Material 3
- AndroidX AppCompat
- Storage Access Framework
- Gradle Kotlin DSL

## Operazioni supportate

- Pulizia cache interna ed esterna dell'app
- Pulizia del contenuto di una cartella scelta tramite il selettore Android
- Analisi dimensione storage app e cartella selezionata
- Statistiche locali delle pulizie
- Cestino/quarantena con ripristino ultimo elemento
- Cartelle multiple persistenti
- Profili pulizia Leggero/Medio/Aggressivo
- Gestione cartelle salvate con attivazione/disattivazione
- Elenco quarantena con ripristino elemento specifico
- Ripristino nella sottocartella originale
- Retention quarantena 7/30/90 giorni o manuale
- Quarantena duplicati mantenendo primo o più recente
- Lingua italiano/inglese
- Tema chiaro/scuro

## Limiti Android

Una normale applicazione Android non può accedere alle cache di altre app, ai dati di sistema, a APT/Snap/Flatpak/Docker, cron, systemd, kernel o a sudo/root. Android inoltre non garantisce cancellazione sicura su flash storage.

Le operazioni Ubuntu-only non vengono emulate o simulate:

- cache browser e altre app
- APT, Snap, Flatpak, Docker
- kernel, cron, systemd, sudo/root
- TRIM
- shred garantito
- ClamAV

## Build

Requisiti:

- JDK 21
- Android SDK 35
- Gradle 8.9 tramite wrapper

```bash
./gradlew assembleDebug
```

Il progetto usa `minSdk 26` e `targetSdk 35`.

## Privacy

La cartella selezionata viene aperta tramite Storage Access Framework. Il permesso persistente è limitato alla cartella scelta. L'app non invia dati a servizi esterni.
