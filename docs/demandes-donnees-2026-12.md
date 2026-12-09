# Demandes de données à envoyer (7 décembre 2026)

Remplace `[Nom]` (ou équivalent) par ta signature. Rien n'a été envoyé.

## Ordre conseillé

Déjà réglés, rien à envoyer : accord du LREC (Madère), accord d'ARPA FVG et historique de la Vallée
d'Aoste, accord de l'Observatoire d'Athènes (09/12, tant que l'app reste gratuite et sert la sécurité ;
il reste à lui demander **comment lire** les données, meteo.gr refusant les scripts).

| # | Destinataire | Adresse | Adresse vérifiée sur | Pourquoi | Enjeu |
|---|---|---|---|---|---|
| 1 | ARPA Lombardia (formulaire, pas de courriel) | [formulaire](https://www.arpalombardia.it/temi-ambientali/meteo-e-clima/form-richiesta-dati/) | — | débits du 01/01 au 07/05/2026 (**fait**) | Italie |
| 2 | ARPA Lombardia | dati.idrometeo@arpalombardia.it | [Guida richiesta dati](https://www.arpalombardia.it/temi-ambientali/meteo-e-clima/guida-richiesta-dati/) | surfaces des bassins, licence | Italie |
| 3 | ARPA Piemonte (d'abord le formulaire journalier, voir §3) | info.meteo@arpa.piemonte.it | [formulaire journalier](https://webgis.arpa.piemonte.it/radar/open-scripts/richiesta_dati_gg_2024.php) | débits depuis le 01/01/2026 | Italie |
| 4 | ARPAL Liguria | info@arpal.liguria.it | **non lue par moi** (le site refuse ; vue dans un résultat de recherche) | licence, non vérifiée à ce jour | Italie |
| 5 | Région Frioul, Unité hydrographique | idrografico@regione.fvg.it | [Reti di monitoraggio](https://www.regione.fvg.it/rafvg/cms/RAFVG/ambiente-territorio/tutela-ambiente-gestione-risorse-naturali/FOGLIA205/) | historique de 136 pluviomètres du temps réel (70 au-dessus de 400 m) | Italie |
| 6 | DRA Açores | info.dra@azores.gov.pt (copie info.sraac@azores.gov.pt) | [gov.pt](https://www.gov.pt/entidades/direcao-regional-do-ambiente), [fiche du réseau](https://sma.idea.azores.gov.pt/geonetwork/static/api/records/7db2640e-6e1a-4239-bf26-0711cd5273e3) | accès REDEHIDRO | 92 comptes rendus (Flores) |
| 7 | Observatoire d'Athènes | lagouvar@noa.gr (copie kotroni@noa.gr) | [iersd.noa.gr](https://www.iersd.noa.gr/en/weather-forecast-and-observation-meteo-gr/) | autorisation meteo.gr | Grèce continentale, ~130 comptes rendus |
| 8 | ARPAS Sardaigne | opendata@arpa.sardegna.it | ils ont déjà répondu | pluie 2024-2026 | test des comptes rendus récents |
| 9 | ARSO Slovénie (facultatif) | gp.arso@gov.si | [gov.si](https://www.gov.si/drzavna-uprava/organi-v-sestavi/agencija-za-okolje/) | débits depuis 2025, licence | 52 comptes rendus |
| 10 | Hydrographie autrichienne (facultatif) | wasserhaushalt@bmluk.gv.at | [bmluk.gv.at](https://www.bmluk.gv.at/themen/wasser/wasser-oesterreich/hydrographie/der-weg-zu-den-daten/Datenbestand_Bezug.html) | débits depuis 2024 | 139 comptes rendus |
| 11 | LREC Madère (facultatif) | lrec@madeira.gov.pt | [lrec.pt](https://www.lrec.pt/) | coordonnées des stations (accord de réutilisation déjà reçu) | positions aujourd'hui déduites de leur carte |
| 12 | IPMA (courtoisie demandée par leur API) | webmaster@ipma.pt | [api.ipma.pt](https://api.ipma.pt/) | signaler l'usage des observations (utilisées depuis le 08/12) | Portugal et Açores, 85 canyons |
| 13 | MeteoHub (compte, pas de courriel) | [meteohub.agenziaitaliameteo.it](https://meteohub.agenziaitaliameteo.it/) | — | sans compte, l'archive s'arrête à 7 jours | historique d'Italie centrale et du sud, pour un futur entraînement |

Aussi, sans courriel : clé [AEMET OpenData](https://opendata.aemet.es/centrodedescargas/altaUsuario) (facultatif, remplace un miroir).

## 1. ARPA Lombardia : le formulaire (fait le 07/12)

À remplir à la main : il se termine par un CAPTCHA. Il envoie les fichiers à l'adresse saisie en
une vingtaine de minutes, avec les débits **non validés**. Vérifié le 07/12 dans ses listes : les 35
capteurs y sont, avec des données à partir du 01/01/2026.

1. Provincia et Località : laisser « Seleziona » ; Tipologia : « Portata fiume ».
2. Surligner les capteurs d'un groupe (le numéro est entre crochets) et les ajouter, 7 au plus.
3. Data Dal 01/01/2026, Data Al 09/05/2026 ; Aggregazione « Giornaliera » ; Formato « CSV ».
4. Email (deux fois), CAPTCHA, envoyer.

5 demandes :

- **Demande 1** (reçue et intégrée le 07/12) : ASOLA - v. Carducci [22511] ; BOVEGNO - ponte Zigole [22077] ; CAMERATA CORNELLO - via Orbrembo 37 [22515] ; CAPRIOLO - SP12 [22078] ; CASTELLANZA - C.so G. Matteotti [10800] ; CASTIGLIONE OLONA - v. XXIV Maggio [22524] ; CAVARIA CON PREMEZZO - v. Cantalupa [22517]
- **Demande 2** (reçue et intégrée le 07/12) : CENE - Ponte [22519] ; CHIAVENNA - Inferno [22512] ; GAMBOLÒ - via Roma [22521] ; GANDELLINO - Grabiasca [22518] ; GAVARDO - SP 116 [10798] ; GERA LARIO - Fuentes [10797] ; LAINATE - SP 109 [22525]
- **Demande 3** (reçue et intégrée le 07/12) : LESMO - Peregallo [10803] ; LODI - v. X Maggio [10799] ; MEZZANA BIGLI - Passerella [22534] ; MILANO - v.Feltre [10804] ; MOLTENO - Cimitero [22516] ; OLGINATE - S.Maria Lavello [10805] ; OPERA - Ponte Matteotti [22531]
- **Demande 4** (reçue et intégrée le 07/12) : ORIO LITTA - v.Francigena [22537] ; PONTI SUL MINCIO - Monzambano [22030] ; SALERANO SUL LAMBRO - SP115 [22522] ; SEVESO - c.so Isonzo [22587] ; SONCINO - v. Brescia [22028] ; SONDALO - Le Prese [10793] ; SONDRIO - Ponte Eifell [10794]
- **Demande 5** (reçue et intégrée le 07/12) : TEGLIO - S. Giacomo [22520] ; TIRANO - Via Poschiavino [22532] ; TRESCORE BALNEARIO - V. Cherio [22588] ; VIGEVANO - SS494 [22027]

La même page donne la pluie (trou de mars-avril 2026 vu dans `build/debit-model/arpalom/`).
Les fichiers reçus vont dans `build/debit-model/lomq/export/` (un dossier par archive), puis
`PYTHONPATH=scripts/debit_model .venv/bin/python scripts/debit_model/fetch_lomq.py --exports-only`.

## 2. ARPA Lombardia (surfaces et licence)

Objet : Superficie dei bacini delle stazioni di portata e condizioni di riutilizzo

> Buongiorno,
>
> sviluppo Descente-Canyon (https://dc-app.fr), un'applicazione Android gratuita e senza pubblicità per chi
> pratica il torrentismo. L'applicazione stima la portata nelle forre per aiutare a decidere se è sicuro
> scendere; la stima è calcolata a partire dalla pioggia e dalle stazioni idrometriche.
>
> Uso le serie di portata e di precipitazione di Open Data Lombardia. Vi chiedo:
>
> 1. la superficie del bacino sotteso (km²) delle 35 stazioni di portata dell'insieme nf78-nj6b: non
>    l'ho trovata né in SIDRO né nelle schede di stazione;
> 2. se i dati di portata dal 02/01/2026 al 07/05/2026 saranno pubblicati su Open Data;
> 3. se i dati ottenuti con il form di richiesta possono essere riutilizzati nell'applicazione, citando
>    «ARPA Lombardia».
>
> Grazie per il vostro lavoro e per la risposta.
> Cordiali saluti,
> [Nome Cognome]

## 3. ARPA Piemonte

### D'abord le formulaire journalier (sans courriel)

[Richiesta dati giornalieri](https://webgis.arpa.piemonte.it/radar/open-scripts/richiesta_dati_gg_2024.php) :
données depuis le 01/01/2025, envoyées en CSV en 15 minutes au plus, 8 stations par envoi, somme
anti-spam à saisir à la main. Paramètre « Altezza idrometrica », période 01/01/2026 à la veille,
format csv. Le fichier ne contient que les hauteurs d'eau ; `fetch_pieq.py` les convertit.
**Les 5 envois sont reçus et intégrés (07/12)** ; Basaluzzo Orba manque dans le fichier de l'envoi 5. `build/debit-model/pieq/formulaire.js`, collé dans la console
du navigateur, préremplit les autres (`remplir(2)`…). Poser les zips reçus à la racine.

Envois (sans les stations dont la courbe de tarage n'est pas utilisable) :

1. Candoglia Toce, Domodossola Toce, Tavagnasco Dora Baltea, Spineto Orco, San Benigno Orco, Susa
   Dora Riparia via Mazzini, Borgone Susa Dora Riparia, Pontemaglio Toce
2. Torino Dora Riparia, San Sebastiano Po, San Carlo Anza, Susa Cenischia, Verolengo Dora Baltea,
   Gaiola Stura di Demonte, Fossano Stura di Demonte, Crescentino Po
3. Vinadio Stura di Demonte, Ponte Caddo Bogna, Borgosesia Sesia, Santino San Bernardino,
   Castiglione Torinese Po, Garessio Tanaro, Piantorre Tanaro, Torrette Varaita
4. Pont Soana, Gravellona Strona, Serravalle Scrivia, Guazzora Scrivia,
   Campertogno Sesia, Ponte di Nava Tanaro, Oulx Dora Riparia
5. Montecastello Tanaro, Basaluzzo Orba

Absentes de la liste du formulaire : Cuorgnè Orco, Pontetto Isorno, Borgosesia « fino 2009 », Masera
Melezzo, Baceno Devero, Arquata Scrivia, Pornassino Negrone, Alessandria Bormida.

### Courriel (si le formulaire ne suffit pas)

Objet : Portate giornaliere 2026

> Buongiorno,
>
> sviluppo Descente-Canyon (https://dc-app.fr), un'applicazione Android gratuita e senza pubblicità per chi
> pratica il torrentismo. L'applicazione stima la portata nelle forre per aiutare a decidere se è sicuro
> scendere; la stima è calcolata a partire dalla pioggia e dalle stazioni idrometriche.
>
> Uso le portate giornaliere validate (meteoidro, fino al 31/12/2025) e il servizio api_realtime, che
> conserva solo gli ultimi 3 giorni e i livelli. Vi chiedo:
>
> 1. le portate giornaliere (anche provvisorie) dal 01/01/2026, per tutte le stazioni idrometriche;
> 2. le scale di deflusso valide per il 2026;
> 3. se esiste un accesso che conservi più di 3 giorni.
>
> Grazie per il vostro lavoro e per la risposta.
> Cordiali saluti,
> [Nome Cognome]

## 4. ARPAL Liguria

Objet : Condizioni di riutilizzo dei dati OMIRL e delle serie pluviometriche

> Buongiorno,
>
> sviluppo Descente-Canyon (https://dc-app.fr), un'applicazione Android gratuita e senza pubblicità per chi
> pratica il torrentismo. L'applicazione stima la portata nelle forre per aiutare a decidere se è sicuro
> scendere; la stima è calcolata a partire dalla pioggia e dalle stazioni idrometriche.
>
> Vorrei usare la pioggia giornaliera dei vostri pluviometri (rete OMIRL in tempo reale e storico), ma non
> ho trovato la licenza. Potete confermarmi che il riutilizzo è consentito, con quale dicitura per la
> fonte, e se ci sono limiti di frequenza per le richieste automatiche?
>
> Grazie per il vostro lavoro e per la risposta.
> Cordiali saluti,
> [Nome Cognome]

## 5. Région Frioul-Vénétie julienne, Unité hydrographique

La [banque de données de la Région](https://www.regione.fvg.it/rafvg/cms/RAFVG/ambiente-territorio/link/Rete_di_monitoraggio)
est en ligne par intermittence (erreurs 500) et sans inscription, mais s'arrête en 2012 : aucun
pluviomètre n'y a de données à partir de 2013 (vérifié le 07/12 avec son filtre par dates).
La Région publie aussi un
[modèle de demande](https://www.regione.fvg.it/rafvg/export/sites/default/RAFVG/ambiente-territorio/tutela-ambiente-gestione-risorse-naturali/FOGLIA205/modulistica/modello_richiesta_dati.pdf)
(PDF, à joindre si on te le demande ; il exige nom, adresse, commune et téléphone).

Objet : Richiesta dati pluviometrici giornalieri (rete regionale e Protezione Civile)

> Buongiorno,
>
> sviluppo Descente-Canyon (https://dc-app.fr), un'applicazione Android gratuita e senza pubblicità per chi
> pratica il torrentismo. L'applicazione stima la portata nelle forre per aiutare a decidere se è sicuro
> scendere; la stima è calcolata a partire dalla pioggia e dalle stazioni idrometriche.
>
> Nella vostra banca dati idrometeorologica online non trovo dati pluviometrici successivi al 2012. Vi
> chiedo, per tutti i pluviometri della rete regionale e della Protezione Civile del Friuli Venezia
> Giulia:
>
> 1. le precipitazioni giornaliere dal 01/01/2015 (se possibile dal 2012) a oggi, anche non validate,
>    preferibilmente in CSV;
> 2. codici, nomi, coordinate e quota delle stazioni;
> 3. la convenzione del giorno (orario di inizio e fine, ora solare o UTC);
> 4. le condizioni di riutilizzo e la dicitura da usare per la fonte.
>
> Se questi dati sono già scaricabili altrove, vi prego di indicarmi dove.
>
> Grazie per il vostro lavoro e per la risposta.
> Cordiali saluti,
> [Nome Cognome]

## 6. Direção Regional do Ambiente (Açores)

Objet : Acesso aos dados de precipitação da REDEHIDRO

> Exmos. Senhores,
>
> Desenvolvo a Descente-Canyon (https://dc-app.fr), uma aplicação Android gratuita e sem publicidade que
> estima o caudal nas ribeiras para a segurança dos praticantes de canyoning, nomeadamente nas Flores.
>
> A Rede Hidrometeorológica dos Açores indica que o acesso a mais informação se faz com credenciais.
> Seria possível obter: o histórico da precipitação diária (desde 2015, se existir), um acesso aos
> valores recentes, as coordenadas das estações e as condições de reutilização?
>
> Com os melhores cumprimentos,
> [Nome]

## 7. National Observatory of Athens

Subject: Permission to use NOANN rainfall data in a free canyoning safety app

> Dear Dr Lagouvardos,
>
> I develop Descente-Canyon (https://dc-app.fr), a free, ad-free Android app for canyoners. It estimates
> the water flow in canyons from observed rainfall, to help decide whether a descent is safe.
>
> NOANN is the only dense rain network I found in the mountains of mainland Greece. Would you allow the
> use of daily rainfall (history since 2015 and the latest days), credited to the National Observatory of
> Athens / meteo.gr? If so, which access do you prefer? I will not collect anything without your
> agreement.
>
> Kind regards,
> [Name]

## 8. ARPAS Sardaigne

Objet : Dati di pioggia giornaliera 2024-2026

> Buongiorno,
>
> vi ringrazio ancora per l'autorizzazione a usare il flusso degli ultimi 7 giorni in Descente-Canyon.
> Sul portale «Rete meteo ARPAS» ho trovato lo storico fino al 2023. Sarebbe possibile avere la pioggia
> giornaliera dei pluviometri per il 2024, il 2025 e il 2026?
>
> Grazie per il vostro lavoro e per la risposta.
> Cordiali saluti,
> [Nome Cognome]

## 9. ARSO (Slovénie)

Ne pas utiliser le [formulaire de commande](https://www.gov.si/assets/organi-v-sestavi/ARSO/O-Agenciji/Narocilo-storitve-pravna-oseba.pdf)
d'ARSO : il est prévu pour les entreprises et engage à payer la prestation selon leur tarif.

Subject: Daily discharge data since 2025 and reuse conditions

> Dear Sir or Madam,
>
> I develop Descente-Canyon (https://dc-app.fr), a free, ad-free Android app for canyoners that estimates
> water flow in canyons for their safety. I use the daily discharge of your hydrological archive (up to
> 2024) and the last 30 days published online. Could you tell me:
>
> 1. how to obtain the daily discharge from 1 January 2025, even provisional;
> 2. under which conditions and with which attribution these data may be reused;
> 3. the catchment areas of the stations that are not in your 2013 table of return periods.
>
> Kind regards,
> [Name]

## 10. Hydrographie autrichienne

Betreff: Tagesmittel des Durchflusses ab 2024

> Sehr geehrte Damen und Herren,
>
> ich entwickle Descente-Canyon (https://dc-app.fr), eine kostenlose und werbefreie Android-App für
> Canyoning, die zur Sicherheit den Wasserstand in Schluchten schätzt. Aus eHYD verwende ich die
> Tagesmittel des Durchflusses bis Ende 2023. Gibt es einen Zugang zu den Tagesmitteln ab 2024, auch
> ungeprüft, und zu den laufenden Werten über mehrere Tage? Welche Quellenangabe wünschen Sie?
>
> Mit freundlichen Grüßen
> [Name]

## 11. LREC (Madère) : coordonnées seulement

Réponds de préférence au courriel par lequel ils ont donné leur accord.

Objet : Coordenadas das estações meteorológicas

> Exmos. Senhores,
>
> Agradeço novamente a autorização para usar a precipitação publicada em lrec.pt na Descente-Canyon.
> A página não indica a posição das estações: seria possível enviar-me as coordenadas (latitude,
> longitude e altitude)?
>
> Com os melhores cumprimentos,
> [Nome]

## 12. IPMA (courtoisie)

Leur page demande de signaler l'usage de l'API. Conditions lues le 08/12 : citer la source (fait dans
l'app), pas de but lucratif.

Objet : Utilização da API de observações do IPMA

> Exmos. Senhores,
>
> Informo que a Descente-Canyon (https://dc-app.fr), uma aplicação Android gratuita e sem publicidade
> para praticantes de canyoning, utiliza as observações horárias de precipitação da vossa API para
> estimar o caudal das ribeiras, nomeadamente nos Açores. A fonte « © IPMA » é indicada na aplicação.
> Os valores são lidos pelo servidor da aplicação algumas vezes por dia.
>
> Com os melhores cumprimentos,
> [Nome]

## 13. MeteoHub (compte)

Créer un compte sur le portail ouvre l'archive des observations (licence CC BY 4.0). Sans lui, les
estimations fonctionnent (7 derniers jours lus chaque jour) ; il servirait à entraîner le modèle avec
ces pluviomètres.
