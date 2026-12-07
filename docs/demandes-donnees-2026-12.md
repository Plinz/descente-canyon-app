# Demandes de données à envoyer (7 décembre 2026)

Remplace `[Nom]` (ou équivalent) par ta signature. Rien n'a été envoyé.

## Ordre conseillé

| # | Destinataire | Adresse | Adresse vérifiée sur | Pourquoi | Enjeu |
|---|---|---|---|---|---|
| 1 | ARPA Lombardia (formulaire, pas de courriel) | [formulaire](https://www.arpalombardia.it/temi-ambientali/meteo-e-clima/form-richiesta-dati/) | — | débits du 01/01 au 07/05/2026 | Italie |
| 2 | LREC Madère | lrec@madeira.gov.pt | [lrec.pt](https://www.lrec.pt/) | autorisation + positions des pluviomètres | 338 comptes rendus |
| 3 | ARPA Lombardia | dati.idrometeo@arpalombardia.it | [Guida richiesta dati](https://www.arpalombardia.it/temi-ambientali/meteo-e-clima/guida-richiesta-dati/) | surfaces des bassins, licence | Italie |
| 4 | ARPA Piemonte | info.meteo@arpa.piemonte.it | [formulaire horaire](https://webgis.arpa.piemonte.it/radar/open-scripts/richiesta_dati_hh_idro_2024.php) | débits depuis le 01/01/2026 | Italie |
| 5 | ARPAL Liguria | info@arpal.liguria.it | **non lue par moi** (le site refuse ; vue dans un résultat de recherche) | licence, non vérifiée à ce jour | Italie |
| 6 | ARPA FVG | meteo@arpa.fvg.it (copie urp@arpa.fvg.it) | [arpa.fvg.it](https://www.arpa.fvg.it/contatti/) | accord pour afficher les données de moins de 24 h | leurs conditions l'exigent |
| 7 | Vallée d'Aoste (formulaire) | [formulaire](https://presidi2.regione.vda.it/str_dataview_download) | — | historique (30 jours seulement aujourd'hui) | Italie |
| 8 | DRA Açores | info.dra@azores.gov.pt (copie info.sraac@azores.gov.pt) | [gov.pt](https://www.gov.pt/entidades/direcao-regional-do-ambiente), [fiche du réseau](https://sma.idea.azores.gov.pt/geonetwork/static/api/records/7db2640e-6e1a-4239-bf26-0711cd5273e3) | accès REDEHIDRO | 92 comptes rendus (Flores) |
| 9 | Observatoire d'Athènes | lagouvar@noa.gr (copie kotroni@noa.gr) | [iersd.noa.gr](https://www.iersd.noa.gr/en/weather-forecast-and-observation-meteo-gr/) | autorisation meteo.gr | Grèce continentale, ~130 comptes rendus |
| 10 | ARPAS Sardaigne | opendata@arpa.sardegna.it | ils ont déjà répondu | pluie 2024-2026 | test des comptes rendus récents |
| 11 | ARSO Slovénie (facultatif) | gp.arso@gov.si | [gov.si](https://www.gov.si/drzavna-uprava/organi-v-sestavi/agencija-za-okolje/) | débits depuis 2025, licence | 52 comptes rendus |
| 12 | Hydrographie autrichienne (facultatif) | wasserhaushalt@bmluk.gv.at | [bmluk.gv.at](https://www.bmluk.gv.at/themen/wasser/wasser-oesterreich/hydrographie/der-weg-zu-den-daten/Datenbestand_Bezug.html) | débits depuis 2024 | 139 comptes rendus |

Aussi, sans courriel : clé [AEMET OpenData](https://opendata.aemet.es/centrodedescargas/altaUsuario) (facultatif, remplace un miroir).

## 1. ARPA Lombardia : le formulaire (à faire en premier)

Il envoie les fichiers à ton adresse en une vingtaine de minutes, avec les débits **non validés**.
Demander le paramètre « Portata », valeurs **journalières**, du 01/01/2026 au 09/05/2026, CSV,
7 stations au plus par demande, soit 5 demandes :

1. Adda - Gera Lario Fuentes ; Adda - Lodi v. X Maggio ; Adda - Olginate S.Maria Lavello ; Adda - Sondalo Le Prese ; Adda - Teglio S. Giacomo ; Bevera - Molteno Cimitero ; Certesa - Seveso c.so Isonzo
2. Fiume Brembo - Camerata Cornello via Orbrembo 37 ; Fiume Cherio - Trescore Balneario V. Cherio ; Fiume Chiese - Asola v. Carducci ; Fiume Chiese - Gavardo SP 116 ; Fiume Mella - Bovegno ponte Zigole ; Fiume Mincio - Ponti sul Mincio Monzambano ; Fiume Ticino - Vigevano SS494
3. Lambro - Lesmo Peregallo ; Lambro - Milano v.Feltre ; Lambro - Orio Litta v.Francigena ; Lambro - Salerano sul Lambro SP115 ; Liro - Chiavenna Inferno ; Lura - Lainate SP 109 ; Oglio - Capriolo SP12
4. Oglio - Soncino v. Brescia ; Olona - Castellanza C.so G. Matteotti ; Olona - Castiglione Olona v. XXIV Maggio ; Opera Ponte Matteotti ; Serio - Cene Ponte ; Serio - Gandellino Grabiasca ; Torrente Agogna - Mezzana Bigli Passerella
5. Torrente Arno - Cavaria con Premezzo v. Cantalupa ; Torrente Mallero - Sondrio Ponte Eifell ; Torrente Poschiavino - Tirano Via Poschiavino ; Torrente Terdoppio - Gambolò via Roma

La même page donne la pluie (trou de mars-avril 2026 vu dans `build/debit-model/arpalom/`).
Quand tu as les fichiers, donne-les-moi : je les ajoute aux séries.

## 2. LREC (Madère)

Objet : Pedido de autorização para reutilizar dados de precipitação

> Exmos. Senhores,
>
> Desenvolvo a Descente-Canyon (https://dc-app.fr), uma aplicação Android gratuita e sem publicidade para
> praticantes de canyoning. A aplicação estima o caudal nas ribeiras, a partir da chuva observada, para
> ajudar a decidir se é seguro descer. Muitas das ribeiras percorridas ficam na Madeira.
>
> Os dados meteorológicos publicados em lrec.pt (Dados Meteorológicos) seriam muito úteis, mas não
> encontrei uma licença de reutilização. Poderiam indicar-me:
>
> 1. se autorizam a utilização da precipitação (histórico e valores recentes), com indicação da fonte
>    «LREC»;
> 2. as coordenadas das estações;
> 3. a forma de acesso que preferem (frequência dos pedidos, ficheiro, API).
>
> Com os melhores cumprimentos,
> [Nome]

## 3. ARPA Lombardia (surfaces et licence)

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

## 4. ARPA Piemonte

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

## 5. ARPAL Liguria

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

## 6. ARPA FVG

Objet : Richiesta di accordo per l'uso dei dati in tempo reale

> Buongiorno,
>
> sviluppo Descente-Canyon (https://dc-app.fr), un'applicazione Android gratuita e senza pubblicità per chi
> pratica il torrentismo. L'applicazione stima la portata nelle forre per aiutare a decidere se è sicuro
> scendere; la stima è calcolata a partire dalla pioggia e dalle stazioni idrometriche.
>
> Uso i dati di precipitazione di meteo.fvg.it citando «ARPA FVG - OSMER e GRN». Le vostre condizioni non
> consentono di ripubblicare i dati in tempo reale prima di 24 ore. Vi chiedo l'accordo per usarli nel
> calcolo della stima e, se necessario per la sicurezza, mostrarne il totale recente con la fonte.
> Se l'accordo non è possibile, vi prego di dirmelo e mi adeguerò.
>
> Grazie per il vostro lavoro e per la risposta.
> Cordiali saluti,
> [Nome Cognome]

## 7. Vallée d'Aoste : champ « motif » du formulaire

> Stima gratuita della portata nelle forre per la sicurezza di chi pratica il torrentismo (applicazione
> Descente-Canyon, https://dc-app.fr). Richiedo la precipitazione giornaliera dei pluviometri dal 2015,
> con citazione della fonte.

## 8. Direção Regional do Ambiente (Açores)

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

## 9. National Observatory of Athens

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

## 10. ARPAS Sardaigne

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

## 11. ARSO (Slovénie)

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

## 12. Hydrographie autrichienne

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
