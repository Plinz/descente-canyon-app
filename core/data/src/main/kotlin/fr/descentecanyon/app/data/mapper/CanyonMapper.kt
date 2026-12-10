package fr.descentecanyon.app.data.mapper

import fr.descentecanyon.app.data.local.catalog.entity.BibliographyEntryEntity
import fr.descentecanyon.app.data.local.catalog.entity.CanyonEntity
import fr.descentecanyon.app.data.local.catalog.entity.CanyonTrackEntity
import fr.descentecanyon.app.data.local.catalog.entity.GeoPointEntity
import fr.descentecanyon.app.data.local.catalog.entity.RegulationTextEntity
import fr.descentecanyon.app.data.local.catalog.entity.WatershedEntity
import fr.descentecanyon.app.data.local.user.entity.DebitEntity
import fr.descentecanyon.app.data.local.user.entity.PhotoEntity
import fr.descentecanyon.app.data.remote.dto.ScrapedCanyonDetail
import fr.descentecanyon.app.data.remote.dto.ScrapedDebit
import fr.descentecanyon.app.data.remote.dto.ScrapedGeoPoint
import fr.descentecanyon.app.data.remote.dto.ScrapedPhoto
import fr.descentecanyon.app.domain.model.BibliographyEntry
import fr.descentecanyon.app.domain.model.BibliographyKind
import fr.descentecanyon.app.domain.model.Canyon
import fr.descentecanyon.app.domain.model.CanyonDetail
import fr.descentecanyon.app.domain.model.CanyonPhoto
import fr.descentecanyon.app.domain.model.CanyonSourceType
import fr.descentecanyon.app.domain.model.CanyonSummary
import fr.descentecanyon.app.domain.model.CanyonTrack
import fr.descentecanyon.app.domain.model.CanyonWatershed
import fr.descentecanyon.app.domain.model.Debit
import fr.descentecanyon.app.domain.model.GeoBounds
import fr.descentecanyon.app.domain.model.GeoPoint
import fr.descentecanyon.app.domain.model.GeoPointSource
import fr.descentecanyon.app.domain.model.GeoPointType
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.Regulation
import fr.descentecanyon.app.domain.model.ResourceType
import java.time.LocalDate

// --- Entity -> Domain ---

fun CanyonEntity.toDomain(): Canyon = Canyon(
    id = id,
    nom = nom,
    nomComplet = nomComplet,
    pays = pays,
    region = region,
    departement = departement,
    commune = commune,
    communes = communesJson.fromJsonStringList(),
    massif = massif,
    bassin = bassin,
    coursEau = coursEau,
    cotation = cotation,
    altitudeDepart = altitudeDepart,
    denivele = denivele,
    longueur = longueur,
    cascadeMax = cascadeMax,
    cordeMin = cordeMin,
    tempsApproche = tempsApproche,
    tempsDescente = tempsDescente,
    tempsRetour = tempsRetour,
    navette = navette,
    interet = interet.normalizedInterest(),
    nbVotes = nbVotes,
    url = url,
    hasSpecificRegulation = hasSpecificRegulation,
    isForbidden = isForbidden,
    lastUpdated = lastUpdated,
    sourceType = sourceType.toDomainSourceType(),
    sourceKey = sourceKey.ifBlank { "dc:$id" },
)

fun CanyonEntity.toSummary(): CanyonSummary = CanyonSummary(
    id = id,
    nom = nom,
    pays = pays.normalizeCountryName(),
    departement = departement,
    cotation = cotation,
    interet = interet.normalizedInterest().takeUnless { isForbidden },
    url = url,
    isForbidden = isForbidden,
)

fun CanyonEntity.toDetail(
    geoPoints: List<GeoPointEntity>,
    bibliography: List<BibliographyEntryEntity>,
    regulations: List<RegulationTextEntity>,
    tracks: List<CanyonTrackEntity>,
    photos: List<PhotoEntity>,
    debits: List<DebitEntity>,
    watershed: CanyonWatershed?,
): CanyonDetail = CanyonDetail(
    canyon = toDomain(),
    accesAval = accesAval,
    accesAmont = accesAmont,
    approche = approche,
    descente = descente,
    retour = retour,
    engagement = engagement,
    periode = periode,
    geologie = geologie,
    historique = historique,
    remarques = remarques,
    geoPoints = geoPoints.map { it.toDomain() },
    bibliography = bibliography.map { it.toDomain() },
    regulations = regulations.map { it.toDomain() },
    tracks = tracks.map { it.toDomain() },
    photos = photos.map { it.toDomain() },
    debits = debits.map { it.toDomain() },
    watershed = watershed,
)

fun CanyonTrackEntity.toDomain(): CanyonTrack = CanyonTrack(
    id = trackId,
    name = name,
    role = role,
    isPrimary = isPrimary,
    sourceFile = sourceFile,
    pointCount = pointCount,
    geometryJson = geometryJson,
    bounds = listOfNotNull(
        bboxMinLongitude,
        bboxMinLatitude,
        bboxMaxLongitude,
        bboxMaxLatitude,
    ).takeIf { it.size == 4 }?.let {
        GeoBounds(
            minLongitude = it[0],
            minLatitude = it[1],
            maxLongitude = it[2],
            maxLatitude = it[3],
        )
    },
)

fun WatershedEntity.toDomain(): CanyonWatershed = CanyonWatershed(
    areaKm2 = areaKm2,
    geometryJson = geometryJson,
    bounds = listOfNotNull(
        bboxMinLongitude,
        bboxMinLatitude,
        bboxMaxLongitude,
        bboxMaxLatitude,
    ).takeIf { it.size == 4 }?.let {
        GeoBounds(
            minLongitude = it[0],
            minLatitude = it[1],
            maxLongitude = it[2],
            maxLatitude = it[3],
        )
    },
)

fun BibliographyEntryEntity.toDomain(): BibliographyEntry = BibliographyEntry(
    id = id,
    kind = runCatching { BibliographyKind.valueOf(kind) }.getOrDefault(BibliographyKind.RESOURCE),
    resourceType = resourceType?.let { runCatching { ResourceType.valueOf(it) }.getOrNull() },
    title = title,
    authors = authorsJson.fromJsonStringList(),
    publicationYear = publicationYear,
    reference = reference,
    editor = editor,
    status = status,
    scale = scale,
    detailUrl = detailUrl,
    url = url,
)

fun RegulationTextEntity.toDomain(): Regulation = Regulation(
    id = id,
    status = status,
    action = action,
    title = title,
    summary = summary,
    remark = remark,
    details = details,
    effectiveDate = effectiveDate,
    textUrl = textUrl,
    attachments = attachmentsJson.fromJsonAttachments(),
)

fun GeoPointEntity.toDomain(): GeoPoint = GeoPoint(
    id = id,
    canyonId = canyonId,
    type = GeoPointType.entries.firstOrNull { it.name == type } ?: GeoPointType.UNKNOWN,
    latitude = latitude,
    longitude = longitude,
    title = title,
    remark = remark,
    source = when (source) {
        null -> GeoPointSource.SITE

        // An unknown source is not trusted as a point of the site.
        else -> GeoPointSource.entries.firstOrNull { it.name == source } ?: GeoPointSource.ESTIMATED
    },
)

fun DebitEntity.toDomain(): Debit = Debit(
    id = id,
    canyonId = canyonId,
    canyonNom = null,
    date = DateParser.parseToLocalDate(date) ?: LocalDate.of(1970, 1, 1),
    niveau = NiveauDebit.entries.firstOrNull { it.name == niveau } ?: NiveauDebit.INCONNU,
    auteur = auteur,
    isDescended = isDescended,
    waterTemperature = waterTemperature,
    airTemperature = airTemperature,
    commentaire = commentaire,
)

fun ScrapedDebit.toDomain(): Debit = Debit(
    canyonId = canyonId,
    canyonNom = canyonNom.ifBlank { null },
    date = DateParser.parseToLocalDate(date) ?: LocalDate.of(1970, 1, 1),
    niveau = NiveauDebit.entries.firstOrNull { it.name == niveauRaw } ?: NiveauDebit.INCONNU,
    auteur = auteur,
    isDescended = isDescended,
    waterTemperature = waterTemperature,
    airTemperature = airTemperature,
    commentaire = commentaire,
)

fun PhotoEntity.toDomain(): CanyonPhoto = CanyonPhoto(
    id = id,
    canyonId = canyonId,
    url = url,
    thumbnailUrl = thumbnailUrl,
    auteur = auteur,
    description = description,
    localPath = localPath,
)

// --- Scraped DTO -> Entity ---

fun ScrapedCanyonDetail.toEntity(): CanyonEntity = CanyonEntity(
    id = id,
    nom = nom,
    nomComplet = nomComplet,
    pays = pays,
    region = region,
    departement = departement,
    commune = commune,
    massif = massif,
    cotation = cotation,
    altitudeDepart = altitudeDepart,
    denivele = denivele,
    longueur = longueur,
    cascadeMax = cascadeMax,
    cordeMin = cordeMin,
    tempsApproche = tempsApproche,
    tempsDescente = tempsDescente,
    tempsRetour = tempsRetour,
    navette = navette,
    interet = interet,
    nbVotes = nbVotes,
    url = url,
    accesAval = accesAval,
    accesAmont = accesAmont,
    approche = approche,
    descente = descente,
    retour = retour,
    engagement = engagement,
    periode = periode,
    sourceType = CanyonSourceType.DESCENTE_CANYON.name,
    sourceKey = "dc:$id",
)

fun ScrapedGeoPoint.toEntity(canyonId: Int): GeoPointEntity = GeoPointEntity(
    canyonId = canyonId,
    type = type,
    latitude = latitude,
    longitude = longitude,
    title = title,
    remark = remark,
)

fun ScrapedDebit.toEntity(): DebitEntity = DebitEntity(
    canyonId = canyonId,
    date = DateParser.parseToIsoString(date) ?: date,
    niveau = niveauRaw,
    auteur = auteur,
    isDescended = isDescended,
    waterTemperature = waterTemperature,
    airTemperature = airTemperature,
    commentaire = commentaire,
)

fun ScrapedPhoto.toEntity(): PhotoEntity = PhotoEntity(
    canyonId = canyonId,
    url = url,
    thumbnailUrl = thumbnailUrl,
    auteur = auteur,
    description = description,
)

private fun String.toDomainSourceType(): CanyonSourceType = runCatching { CanyonSourceType.valueOf(this) }
    .getOrDefault(CanyonSourceType.DESCENTE_CANYON)
