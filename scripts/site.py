#!/usr/bin/env python3
"""Writes the project site (docs/index.html and docs/en/index.html) from one template.

The texts of both languages live here, so the pages stay in step. Run after editing:
    python3 scripts/site.py
Images come from scripts/site-images.sh. The layout follows the site of Rapport, a sister
project, with Gym Sync's colours (docs/assets/site.css).
"""
from pathlib import Path

REPO = "https://github.com/kvn-stgl/lanista-sync"
PLAY = "https://play.google.com/store/apps/details?id=gdn.stieglitz.lanistasync"
# Until the app is live on Google Play, the download button points to the GitHub releases.
# Set to True once the listing is public, then run this script again.
PLAY_LIVE = False
DOWNLOAD = PLAY if PLAY_LIVE else f"{REPO}/releases/latest"

ICONS = {
    "sync": '<path d="M17.65 6.35A7.96 7.96 0 0 0 12 4a8 8 0 1 0 7.73 10h-2.08A6 6 0 1 1 12 6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35Z"/>',
    "heart": '<path d="M12 20.3 10.6 19C5.6 14.5 2.5 11.7 2.5 8.3 2.5 5.5 4.7 3.3 7.5 3.3c1.6 0 3.1.7 4.5 2 1.4-1.3 2.9-2 4.5-2 2.8 0 5 2.2 5 5 0 3.4-3.1 6.2-8.1 10.7L12 20.3Z"/>',
    "eye": '<path d="M12 5c5 0 9 4.5 10 7-1 2.5-5 7-10 7S3 14.5 2 12c1-2.5 5-7 10-7Zm0 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8Zm0 2a2 2 0 1 1 0 4 2 2 0 0 1 0-4Z"/>',
    "dumbbell": '<path d="m20.57 14.86 1.43-1.43L20.57 12 17 15.57 8.43 7 12 3.43 10.57 2 9.14 3.43 7.71 2 5.57 4.14 4.14 2.71 2.71 4.14l1.43 1.43L2 7.71l1.43 1.43L2 10.57 3.43 12 7 8.43 15.57 17 12 20.57 13.43 22l1.43-1.43L16.29 22l2.14-2.14 1.43 1.43 1.43-1.43-1.43-1.43L22 16.29l-1.43-1.43Z"/>',
    "lock": '<path d="M7 10V7a5 5 0 0 1 10 0v3h1a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2h1Zm2 0h6V7a3 3 0 0 0-6 0v3Z"/>',
    "key": '<path d="M12.65 10A6 6 0 1 0 12.65 14H17v4h4v-4h2v-4H12.65ZM7 14a2 2 0 1 1 0-4 2 2 0 0 1 0 4Z"/>',
    "shield": '<path d="M12 1 3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4Zm-2 16-4-4 1.41-1.41L10 14.17l6.59-6.59L18 9l-8 8Z"/>',
    "check": '<path d="m9.5 16.2-4.2-4.2-1.4 1.4 5.6 5.6 11-11-1.4-1.4-9.6 9.6Z"/>',
    "download": '<path d="M11 3h2v9.2l3.3-3.3 1.4 1.4L12 16l-5.7-5.7 1.4-1.4 3.3 3.3V3ZM4 19h16v2H4v-2Z"/>',
    "code": '<path d="m8.6 16.6-4.6-4.6 4.6-4.6L7.2 6 1.2 12l6 6 1.4-1.4Zm6.8 0 4.6-4.6-4.6-4.6L16.8 6l6 6-6 6-1.4-1.4Z"/>',
}


def icon(name):
    return f'<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">{ICONS[name]}</svg>'


T = {
    "de": dict(
        lang="de", path="", other="en/", other_label="English", root="",
        title="Gym Sync: Lanista und Technogym nach Health Connect",
        description="Gym Sync überträgt deine Trainings aus Lanista und Technogym automatisch nach Health Connect. Kostenlos, ohne Werbung, quelloffen.",
        nav=["Funktionen", "Screenshots", "Datenschutz"],
        eyebrow="Für Android, kostenlos und quelloffen",
        h1="Dein Training in Health Connect.",
        lead="Gym Sync überträgt deine Trainings aus Lanista und Technogym nach Health Connect. Dort sehen Google Fit, Fitbit, Samsung Health und andere Apps, was du im Studio geleistet hast.",
        play="Bei Google Play laden" if PLAY_LIVE else "Herunterladen", source="Quellcode",
        facts=["Kostenlos", "Ohne Werbung", "Quelloffen"],
        alt_screens=["Übersicht mit Sync-Status und Statistik", "Liste der übertragenen Trainings", "Details eines Trainings mit Übungen und Messwerten", "Einrichtung von Health Connect", "Einstellungen"],
        f_kicker="Funktionen", f_h2="Einmal einrichten, dann läuft es", f_lead="Gym Sync liest deine eigenen Trainings aus den Diensten, die du verbindest, und schreibt sie nach Health Connect, die Gesundheitsdatenbank von Android.",
        features=[
            ("sync", "i-teal", "Automatisch", "Etwa alle sechs Stunden überträgt Gym Sync neue und geänderte Trainings. Steht eines in beiden Diensten, kommt es nur einmal an. Auf Wunsch sofort per Knopfdruck."),
            ("dumbbell", "i-coral", "Kraft und Ausdauer", "Jeder Satz mit Übung und Wiederholungen, dazu Strecken. Aus Lanista auch dein Körpergewicht, aus Technogym etwa Herzfrequenz, Leistung und Höhenmeter der Ausdauergeräte."),
            ("eye", "i-deep", "Nachvollziehbar", "Für jedes Training siehst du, was aus dem Dienst kam, wie es in Health Connect steht und was sich nicht abbilden ließ. Mit Vorschau ohne Schreiben."),
            ("heart", "i-amber", "Kalorien, wenn du willst", "Technogym liefert sie mit. Für Lanista schätzt Gym Sync sie auf Wunsch, bewusst vorsichtig und aus deinem Körpergewicht in Health Connect."),
        ],
        g_kicker="Screenshots", g_h2="So sieht Gym Sync aus", g_lead="Material Design 3, auf Deutsch und Englisch, hell und dunkel.",
        s_kicker="In drei Schritten", s_h2="Vom Studio nach Health Connect",
        steps=[("Dienste verbinden", "Lanista, Technogym oder beide, mit dem Konto, das du dort schon hast."),
               ("Health Connect erlauben", "Gym Sync fragt nur nach den Rechten, die deine Dienste brauchen."),
               ("Fertig", "Der erste Sync überträgt deine letzten Trainings. Danach hält Gym Sync Health Connect selbst aktuell.")],
        p_h2="Deine Daten bleiben bei dir", p_lead="Gym Sync hat keinen eigenen Server. Deine Trainings fließen nur zwischen deinen Diensten und Health Connect auf deinem Handy.",
        p_more="Zur Datenschutzerklärung", privacy_href="privacy/de/",
        privacy=[("lock", "Kein eigener Server", "Kein Konto beim Entwickler, kein Tracking, keine Analyse, keine Werbung."),
                 ("key", "Anmeldung verschlüsselt", "Von Lanista behält die App nur ein Anmelde-Token, nicht das Passwort. Für Technogym speichert sie E-Mail und Passwort, wenn du zustimmst, und löscht sie beim Trennen. Alles verschlüsselt mit dem Android Keystore."),
                 ("shield", "Nur eigene Einträge", "In Lanista und Technogym schreibt Gym Sync nie. In Health Connect ändert und löscht es nur, was es selbst geschrieben hat.")],
        c_h2="Probier es aus", c_lead="Gym Sync ist kostenlos, ohne Werbung und quelloffen. Du brauchst ein Konto in einem Studio, das Lanista oder Technogym nutzt.",
        footer_note="Früher Lanista Sync. Inoffizielles Projekt, nicht mit Lanista oder Technogym verbunden.", footer_links=["Datenschutz", "Quellcode", "Änderungen", "Fehler melden"],
    ),
    "en": dict(
        lang="en", path="en/", other="../", other_label="Deutsch", root="../",
        title="Gym Sync: Lanista and Technogym to Health Connect",
        description="Gym Sync copies your trainings from Lanista and Technogym to Health Connect, automatically. Free, no ads, open source.",
        nav=["Features", "Screenshots", "Privacy"],
        eyebrow="For Android, free and open source",
        h1="Your training in Health Connect.",
        lead="Gym Sync copies your trainings from Lanista and Technogym to Health Connect. There, Google Fit, Fitbit, Samsung Health and other apps see what you did at the gym.",
        play="Get it on Google Play" if PLAY_LIVE else "Download", source="Source code",
        facts=["Free", "No ads", "Open source"],
        alt_screens=["Overview with sync status and stats", "List of transferred trainings", "Details of a training with exercises and measured values", "Setting up Health Connect", "Settings"],
        f_kicker="Features", f_h2="Set it up once, then it runs", f_lead="Gym Sync reads your own trainings from the services you connect and writes them to Health Connect, Android's health data store.",
        features=[
            ("sync", "i-teal", "Automatic", "About every six hours Gym Sync transfers new and changed trainings. One that both services have arrives only once. Or right away at the tap of a button."),
            ("dumbbell", "i-coral", "Strength and endurance", "Every set with exercise and repetitions, plus distances. From Lanista also your body weight, from Technogym what cardio machines record, such as heart rate, power and ascent."),
            ("eye", "i-deep", "Transparent", "For every training you see what came from the service, how it is stored in Health Connect and what could not be represented. With a preview that writes nothing."),
            ("heart", "i-amber", "Calories, if you like", "Technogym delivers them. For Lanista, Gym Sync estimates them if you turn it on, deliberately conservative and from your body weight in Health Connect."),
        ],
        g_kicker="Screenshots", g_h2="What Gym Sync looks like", g_lead="Material Design 3, in English and German, light and dark.",
        s_kicker="Three steps", s_h2="From the gym to Health Connect",
        steps=[("Connect services", "Lanista, Technogym or both, with the account you already have there."),
               ("Allow Health Connect", "Gym Sync asks only for the permissions your services need."),
               ("Done", "The first sync transfers your recent trainings. After that, Gym Sync keeps Health Connect up to date on its own.")],
        p_h2="Your data stays with you", p_lead="Gym Sync has no server of its own. Your trainings flow only between your services and Health Connect on your phone.",
        p_more="Read the privacy policy", privacy_href="../privacy/",
        privacy=[("lock", "No server of its own", "No developer account, no tracking, no analytics, no ads."),
                 ("key", "Encrypted login", "From Lanista the app keeps only a login token, not the password. For Technogym it stores email and password if you agree, and deletes them when you disconnect. All encrypted with the Android Keystore."),
                 ("shield", "Only its own records", "Gym Sync never writes to Lanista or Technogym. In Health Connect it changes and deletes only what it wrote itself.")],
        c_h2="Give it a try", c_lead="Gym Sync is free, without ads and open source. You need an account at a gym that uses Lanista or Technogym.",
        footer_note="Formerly Lanista Sync. Unofficial project, not affiliated with Lanista or Technogym.", footer_links=["Privacy", "Source code", "Changelog", "Report a problem"],
    ),
}


def page(t):
    r = t["root"]
    lang = t["lang"]
    shots = "\n".join(
        f'        <figure><img src="{r}assets/img/screen-{lang}-{i + 1}.webp" width="540" height="960" loading="lazy" alt="{alt}"></figure>'
        for i, alt in enumerate(t["alt_screens"])
    )
    features = "\n".join(
        f'''        <article class="card">
          <div class="icon {cls}">{icon(ic)}</div>
          <h3>{h}</h3>
          <p>{p}</p>
        </article>''' for ic, cls, h, p in t["features"]
    )
    steps = "\n".join(f"        <li><strong>{h}</strong><span>{p}</span></li>" for h, p in t["steps"])
    privacy = "\n".join(f"          <li>{icon(ic)}<div><b>{h}</b><span>{p}</span></div></li>" for ic, h, p in t["privacy"])
    facts = "".join(f"<li>{icon('check')}{f}</li>" for f in t["facts"])
    privacy_href = t["privacy_href"]
    fl = t["footer_links"]
    return f'''<!DOCTYPE html>
<!-- Generated by scripts/site.py; edit the texts there. -->
<html lang="{lang}">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{t["title"]}</title>
  <meta name="description" content="{t["description"]}">
  <meta name="theme-color" content="#00483f">
  <link rel="icon" href="{r}logo.svg" type="image/svg+xml">
  <link rel="alternate" hreflang="de" href="https://kvn-stgl.github.io/lanista-sync/">
  <link rel="alternate" hreflang="en" href="https://kvn-stgl.github.io/lanista-sync/en/">
  <meta property="og:title" content="{t["title"]}">
  <meta property="og:description" content="{t["description"]}">
  <meta property="og:image" content="https://kvn-stgl.github.io/lanista-sync/assets/img/feature-{lang}.webp">
  <link rel="stylesheet" href="{r}assets/site.css">
</head>
<body>
  <header class="top">
    <div class="wrap">
      <a class="brand" href="./"><img src="{r}logo.svg" alt="">Gym Sync</a>
      <nav>
        <a class="hide-sm" href="#features">{t["nav"][0]}</a>
        <a class="hide-sm" href="#screenshots">{t["nav"][1]}</a>
        <a class="hide-sm" href="#privacy">{t["nav"][2]}</a>
        <a href="{t["other"]}" hreflang="{'en' if lang == 'de' else 'de'}">{t["other_label"]}</a>
      </nav>
    </div>
  </header>

  <main>
    <div class="hero">
      <div class="wrap">
        <div class="hero-text">
          <span class="eyebrow">{t["eyebrow"]}</span>
          <h1>{t["h1"]}</h1>
          <p class="lead">{t["lead"]}</p>
          <div class="cta">
            <a class="btn btn-primary" href="{DOWNLOAD}">{icon("download")}{t["play"]}</a>
            <a class="btn btn-ghost" href="{REPO}">{icon("code")}{t["source"]}</a>
          </div>
          <ul class="facts">{facts}</ul>
        </div>
        <div class="hero-phones" aria-hidden="true">
          <img src="{r}assets/img/screen-{lang}-2.webp" width="540" height="960" alt="">
          <img src="{r}assets/img/screen-{lang}-1.webp" width="540" height="960" alt="">
        </div>
      </div>
    </div>

    <section id="features">
      <div class="wrap">
        <div class="section-head">
          <span class="kicker">{t["f_kicker"]}</span>
          <h2>{t["f_h2"]}</h2>
          <p>{t["f_lead"]}</p>
        </div>
        <div class="features">
{features}
        </div>
      </div>
    </section>

    <section id="screenshots" class="gallery-section">
      <div class="wrap">
        <div class="section-head">
          <span class="kicker">{t["g_kicker"]}</span>
          <h2>{t["g_h2"]}</h2>
          <p>{t["g_lead"]}</p>
        </div>
        <div class="gallery" tabindex="0">
{shots}
        </div>
      </div>
    </section>

    <section>
      <div class="wrap">
        <div class="section-head">
          <span class="kicker">{t["s_kicker"]}</span>
          <h2>{t["s_h2"]}</h2>
        </div>
        <ol class="steps">
{steps}
        </ol>
      </div>
    </section>

    <section id="privacy">
      <div class="wrap">
        <div class="privacy">
          <div>
            <h2>{t["p_h2"]}</h2>
            <p>{t["p_lead"]}</p>
            <a class="more" href="{privacy_href}">{t["p_more"]} →</a>
          </div>
          <ul>
{privacy}
          </ul>
        </div>
      </div>
    </section>

    <section class="closing">
      <div class="wrap">
        <img src="{r}logo.svg" alt="">
        <h2>{t["c_h2"]}</h2>
        <p>{t["c_lead"]}</p>
        <a class="btn btn-primary" href="{DOWNLOAD}">{icon("download")}{t["play"]}</a>
      </div>
    </section>
  </main>

  <footer>
    <div class="wrap">
      <span>© 2026 Gym Sync. {t["footer_note"]}</span>
      <nav>
        <a href="{privacy_href}">{fl[0]}</a>
        <a href="{REPO}">{fl[1]}</a>
        <a href="{REPO}/blob/main/CHANGELOG.md">{fl[2]}</a>
        <a href="{REPO}/issues">{fl[3]}</a>
      </nav>
    </div>
  </footer>
</body>
</html>
'''


docs = Path(__file__).resolve().parent.parent / "docs"
for t in T.values():
    out = docs / t["path"] / "index.html"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(page(t), encoding="utf-8")
    print("wrote", out.relative_to(docs.parent))
