/*
 * ERYDON-owned CTM-aware POM bridge for the exact supported Complementary
 * Unbound source shape. The shader ZIP is never changed. The vertex stage
 * restores full sprite bounds for recognized repeat-CTM faces, including
 * cropped model elements, so their POM rays share one texture domain.
 * Unknown sprites and invalid lookup data leave ordinary albedo intact.
 */

uniform sampler2D erydonCtmPomLookup;

const int ERYDON_CTM_POM_PAGE_SIDE = 1024;
const float ERYDON_CTM_POM_RECORD_START = 1049600.0;
const float ERYDON_CTM_POM_RECORD_TEXELS = 2.0;
const float ERYDON_CTM_POM_ATLAS_QUANTUM = 16.0;
const float ERYDON_CTM_POM_PHASES_PER_FAMILY = 36.0;
const float ERYDON_CTM_POM_GRID_WIDTH = 6.0;
// Records use at most 14 bits. The flag rides with the flat vertex record.
const int ERYDON_CTM_POM_TILE_LOCAL = 16384;

vec4 erydonCtmPomReadBytes(float linearIndex) {
    int index = int(linearIndex);
    vec4 sampleValue = texelFetch(erydonCtmPomLookup, ivec2(index % 1024, index / 1024), 0);
    return floor(sampleValue * 255.0 + 0.5);
}

float erydonCtmPomDecodeU16(vec2 bytes) {
    return bytes.x + bytes.y * 256.0;
}

bool erydonCtmPomHeaderValid(vec2 currentAtlasSize) {
    if (any(lessThanEqual(currentAtlasSize, vec2(0.0))) ||
        any(greaterThan(currentAtlasSize, vec2(32768.0)))) return false;
    ivec2 pages = ivec2(ceil(currentAtlasSize / 16384.0));
    ivec2 lookupSize = ivec2(1024, 1057 + (pages.x * pages.y - 1) * ERYDON_CTM_POM_PAGE_SIDE);
    // Reject the one-pixel placeholder before reading any other header texel.
    if (any(notEqual(textureSize(erydonCtmPomLookup, 0), lookupSize))) return false;
    vec4 magic = erydonCtmPomReadBytes(0.0);
    if (abs(magic.x - 69.0) > 0.5 ||
        abs(magic.y - 67.0) > 0.5 ||
        abs(magic.z - 80.0) > 0.5 ||
        abs(magic.w - 4.0) > 0.5) {
        return false;
    }

    vec4 atlasBytes = erydonCtmPomReadBytes(1.0);
    vec2 encodedAtlasSize = vec2(
        erydonCtmPomDecodeU16(atlasBytes.xy),
        erydonCtmPomDecodeU16(atlasBytes.zw)
    );
    vec4 lookupBytes = erydonCtmPomReadBytes(3.0);
    vec2 encodedLookupSize = vec2(
        erydonCtmPomDecodeU16(lookupBytes.xy),
        erydonCtmPomDecodeU16(lookupBytes.zw)
    );
    vec4 layoutBytes = erydonCtmPomReadBytes(4.0);
    return all(lessThan(abs(encodedAtlasSize - currentAtlasSize), vec2(0.5))) &&
        all(lessThan(abs(encodedLookupSize - vec2(lookupSize)), vec2(0.5))) &&
        abs(erydonCtmPomDecodeU16(layoutBytes.xy) - ERYDON_CTM_POM_ATLAS_QUANTUM) < 0.5 &&
        abs(erydonCtmPomDecodeU16(layoutBytes.zw) - ERYDON_CTM_POM_PHASES_PER_FAMILY) < 0.5;
}

#ifdef ERYDON_CTM_POM_FRAGMENT_STAGE
// Invocation-local metadata: POM and shadow rays often revisit one CTM tile.
float erydonPomFragmentRecordCount = -1.0;
#endif

float erydonCtmPomRecordCount() {
#ifdef ERYDON_CTM_POM_FRAGMENT_STAGE
    if (erydonPomFragmentRecordCount < 0.0) {
        vec4 counts = erydonCtmPomReadBytes(2.0);
        erydonPomFragmentRecordCount = erydonCtmPomDecodeU16(counts.xy);
    }
    return erydonPomFragmentRecordCount;
#else
    vec4 counts = erydonCtmPomReadBytes(2.0);
    return erydonCtmPomDecodeU16(counts.xy);
#endif
}

vec4 erydonCtmPomReadBoundsPx(float record) {
    float start = ERYDON_CTM_POM_RECORD_START + record * ERYDON_CTM_POM_RECORD_TEXELS;
    vec4 minimumBytes = erydonCtmPomReadBytes(start);
    vec4 sizeBytes = erydonCtmPomReadBytes(start + 1.0);
    return vec4(
        erydonCtmPomDecodeU16(minimumBytes.xy),
        erydonCtmPomDecodeU16(minimumBytes.zw),
        erydonCtmPomDecodeU16(sizeBytes.xy),
        erydonCtmPomDecodeU16(sizeBytes.zw)
    );
}

vec4 erydonCtmPomReadBoundsUv(float record, vec2 currentAtlasSize) {
    vec4 boundsPx = erydonCtmPomReadBoundsPx(record);
    return vec4(boundsPx.xy / currentAtlasSize, boundsPx.zw / currentAtlasSize);
}

int erydonCtmPomFindRecord(vec2 interiorUv, vec2 currentAtlasSize) {
    if (!erydonCtmPomHeaderValid(currentAtlasSize)) return -1;

    vec2 atlasPx = floor(interiorUv * currentAtlasSize);
    if (any(lessThan(atlasPx, vec2(0.0))) ||
        any(greaterThanEqual(atlasPx, currentAtlasSize))) {
        return -1;
    }
    ivec2 cell = ivec2(atlasPx / ERYDON_CTM_POM_ATLAS_QUANTUM);
    ivec2 page = cell / ERYDON_CTM_POM_PAGE_SIDE;
    int pageIndex = page.y * int(ceil(currentAtlasSize.x / 16384.0)) + page.x;
    ivec2 within = cell % ERYDON_CTM_POM_PAGE_SIDE;
    // All records stay after page zero. The remaining quadrant pages follow the record table.
    int occupancy = 1024 + pageIndex * (1024 * 1024) + within.y * 1024 + within.x;
    if (pageIndex > 0) occupancy += 2 * ERYDON_CTM_POM_TILE_LOCAL;
    vec4 entry = erydonCtmPomReadBytes(float(occupancy));
    float encodedRecord = erydonCtmPomDecodeU16(entry.xy);
    float record = encodedRecord - 1.0;
    if (encodedRecord < 0.5 || record >= erydonCtmPomRecordCount()) return -1;

    vec4 boundsPx = erydonCtmPomReadBoundsPx(record);
    if (any(lessThan(atlasPx, boundsPx.xy)) ||
        any(greaterThanEqual(atlasPx, boundsPx.xy + boundsPx.zw))) {
        return -1;
    }
    return int(floor(record + 0.5)) + (entry.z > 0.5 ? ERYDON_CTM_POM_TILE_LOCAL : 0);
}

#ifdef ERYDON_CTM_POM_VERTEX_STAGE
bool erydonCtmPomTiledTag(float renderType) {
    return renderType >= 512.0 && renderType < 25088.0;
}

bool erydonCtmPomReadTiledPair(float renderType, int record, vec2 currentAtlasSize,
                              out vec4 partnerBounds, out int mode) {
    partnerBounds = vec4(0.0);
    mode = -1;
    if (record < 0 || !erydonCtmPomTiledTag(renderType)) return false;

    // One pair is sent on both pieces. The selected stock phase is kept
    // separate from the grout style and the orientation of the two strips.
    int payload = int(renderType) - 512;
    int stock = payload / 12;
    int ordinal = (payload % 12) / 3;
    int orientation = payload % 3;
    vec4 counts = erydonCtmPomReadBytes(2.0);
    int firstGrout = int(erydonCtmPomDecodeU16(counts.zw)) * int(ERYDON_CTM_POM_PHASES_PER_FAMILY);
    int recordCount = int(erydonCtmPomDecodeU16(counts.xy));
    if (stock >= firstGrout || firstGrout + 12 != recordCount) return false;

    vec4 stockPx = erydonCtmPomReadBoundsPx(float(stock));
    if (stockPx.z != stockPx.w) return false;
    int tier = stockPx.z == 16.0 ? 0 : stockPx.z == 32.0 ? 1 : stockPx.z == 64.0 ? 2 : -1;
    if (tier < 0) return false;
    int grout = firstGrout + ordinal * 3 + tier;
    int current = record % ERYDON_CTM_POM_TILE_LOCAL;
    if (current != stock && current != grout) return false;

    vec4 groutPx = erydonCtmPomReadBoundsPx(float(grout));
    if (any(notEqual(stockPx.zw, groutPx.zw))) return false;
    vec4 partnerPx = current == stock ? groutPx : stockPx;
    partnerBounds = vec4(partnerPx.xy / currentAtlasSize, partnerPx.zw / currentAtlasSize);
    mode = orientation + (current == grout ? 3 : 0);
    return true;
}

void erydonCtmPomApplyExactBounds(
    vec2 atlasUv,
    vec2 currentAtlasSize,
    int record,
    inout vec4 spriteBounds,
    inout vec2 localSign,
    inout vec2 spriteRadius,
    inout vec2 spriteMidpoint
) {
    vec4 exactBounds = erydonCtmPomReadBoundsUv(float(record % ERYDON_CTM_POM_TILE_LOCAL), currentAtlasSize);
    vec2 localUv = (atlasUv - exactBounds.xy) / exactBounds.zw;
    spriteBounds = exactBounds;
    localSign = localUv * 2.0 - 1.0;
    spriteRadius = exactBounds.zw * 0.5;
    spriteMidpoint = exactBounds.xy + spriteRadius;
}
#endif

#ifdef ERYDON_CTM_POM_FRAGMENT_STAGE
/*
 * Recognized repeat-CTM faces supply the full sprite record from the vertex
 * stage. Retain lazy fragment resolution for native/unrecognized bounds;
 * interior rays on that fallback path do not read the lookup.
 */
int erydonPomFragmentRecord = -2;
float erydonPomLastTargetRecord = -1.0;
vec2 erydonPomLastTargetMidpoint = vec2(0.0);
// Invocation-local key for consecutive samples in the same crossed tile.
vec2 erydonPomLastLocalTile = vec2(0.0);
bool erydonPomLastLocalTileValid = false;

int erydonCtmPomResolveFragmentRecord() {
    if (erydonPomRecord >= 0) return erydonPomRecord;
    if (erydonPomFragmentRecord == -2) {
        vec2 currentMidpoint = vTexCoordAM.st + 0.5 * vTexCoordAM.pq;
        erydonPomFragmentRecord = erydonCtmPomFindRecord(
            currentMidpoint,
            vec2(atlasSize)
        );
    }
    return erydonPomFragmentRecord;
}

bool erydonCtmPomDominantAxis(vec3 value, out vec3 axis) {
    vec3 magnitude = abs(value);
    float greatest = max(magnitude.x, max(magnitude.y, magnitude.z));
    if (greatest < 0.5) {
        axis = vec3(0.0);
        return false;
    }
    if (magnitude.x >= magnitude.y && magnitude.x >= magnitude.z) {
        axis = vec3(sign(value.x), 0.0, 0.0);
    } else if (magnitude.y >= magnitude.z) {
        axis = vec3(0.0, sign(value.y), 0.0);
    } else {
        axis = vec3(0.0, 0.0, sign(value.z));
    }
    return true;
}

/* Convert crossed local U/V tiles to Synapheia's repeat-grid X/Y offset. */
bool erydonCtmPomRepeatDelta(vec2 localTiles, out vec2 repeatTiles) {
    mat3 viewToWorld = mat3(gbufferModelViewInverse);
    vec3 worldTangent = normalize(viewToWorld * tangent);
    vec3 worldBinormal = normalize(viewToWorld * binormal);
    vec3 worldNormal = normalize(viewToWorld * normal);

    vec3 tangentAxis;
    vec3 binormalAxis;
    vec3 normalAxis;
    if (!erydonCtmPomDominantAxis(worldTangent, tangentAxis) ||
        !erydonCtmPomDominantAxis(worldBinormal, binormalAxis) ||
        !erydonCtmPomDominantAxis(worldNormal, normalAxis)) {
        repeatTiles = vec2(0.0);
        return false;
    }
    if (abs(dot(tangentAxis, binormalAxis)) > 0.25 ||
        abs(dot(tangentAxis, normalAxis)) > 0.25 ||
        abs(dot(binormalAxis, normalAxis)) > 0.25) {
        repeatTiles = vec2(0.0);
        return false;
    }

    vec3 worldDelta = tangentAxis * localTiles.x + binormalAxis * localTiles.y;
    if (normalAxis.y < -0.5) {
        repeatTiles = vec2(worldDelta.x, -worldDelta.z);
    } else if (normalAxis.y > 0.5) {
        repeatTiles = vec2(worldDelta.x, worldDelta.z);
    } else if (normalAxis.z < -0.5) {
        repeatTiles = vec2(-worldDelta.x, -worldDelta.y);
    } else if (normalAxis.z > 0.5) {
        repeatTiles = vec2(worldDelta.x, -worldDelta.y);
    } else if (normalAxis.x < -0.5) {
        repeatTiles = vec2(worldDelta.z, -worldDelta.y);
    } else {
        repeatTiles = vec2(-worldDelta.z, -worldDelta.y);
    }
    return true;
}

vec2 erydonCtmPomTiledAtlasUv(vec2 unwrappedLocalUv) {
    vec2 local = fract(unwrappedLocalUv);
    int orientation = erydonPomTiledMode % 3;
    vec2 aligned = local;
    if (orientation == 1) aligned.x = 1.0 - aligned.x;
    if (orientation == 2) aligned.y = 1.0 - aligned.y;
    vec2 spritePixels = vec2(atlasSize) * vTexCoordAM.pq;
    float width = (spritePixels.x >= 32.0 ? 2.0 : 1.0) / spritePixels.x;
    bool useGrout = aligned.x < width || aligned.y < width;
    bool currentIsGrout = erydonPomTiledMode >= 3;
    vec4 bounds = useGrout == currentIsGrout ? vTexCoordAM : erydonPomTiledPartner;
    // Grout repeats on the adjoining edge. Its next random stone phase is
    // unknown, so an out-of-cell stone sample holds the selected phase's edge.
    vec2 sampleLocal = useGrout ? local : unwrappedLocalUv;
    vec2 halfTexel = 0.5 / spritePixels;
    return bounds.xy + clamp(sampleLocal, halfTexel, 1.0 - halfTexel) * bounds.zw;
}

vec2 erydonCtmPomAtlasUv(vec2 unwrappedLocalUv) {
    if (erydonPomTiledMode >= 0) return erydonCtmPomTiledAtlasUv(unwrappedLocalUv);
    vec2 wrapped = fract(unwrappedLocalUv);
    vec2 ordinaryUv = vTexCoordAM.st + wrapped * vTexCoordAM.pq;
    bool crossed =
        unwrappedLocalUv.x < 0.0 || unwrappedLocalUv.x >= 1.0 ||
        unwrappedLocalUv.y < 0.0 || unwrappedLocalUv.y >= 1.0;
    if (!crossed) {
        return vTexCoordAM.st + unwrappedLocalUv * vTexCoordAM.pq;
    }
    int resolvedRecord = erydonCtmPomResolveFragmentRecord();
    if (resolvedRecord < 0) return ordinaryUv;
    if (resolvedRecord >= ERYDON_CTM_POM_TILE_LOCAL) {
        // A grout seam closes the height field. Keep the ray in the selected tile.
        vec2 halfTexel = 0.5 / (vec2(atlasSize) * vTexCoordAM.pq);
        return vTexCoordAM.st + clamp(unwrappedLocalUv, halfTexel, 1.0 - halfTexel) * vTexCoordAM.pq;
    }

    vec2 localTile = floor(unwrappedLocalUv);
    if (erydonPomLastLocalTileValid && all(equal(localTile, erydonPomLastLocalTile))) {
        return erydonPomLastTargetMidpoint + (wrapped - 0.5) * vTexCoordAM.pq;
    }
    // A miss can alter the shared target midpoint even when this key is not cacheable.
    erydonPomLastLocalTileValid = false;
    vec2 repeatDelta;
    if (!erydonCtmPomRepeatDelta(localTile, repeatDelta)) {
        return ordinaryUv;
    }

    float currentRecord = float(resolvedRecord);
    float familyBase =
        floor(currentRecord / ERYDON_CTM_POM_PHASES_PER_FAMILY) *
        ERYDON_CTM_POM_PHASES_PER_FAMILY;
    float phase = currentRecord - familyBase;
    vec2 phaseXY = vec2(
        mod(phase, ERYDON_CTM_POM_GRID_WIDTH),
        floor(phase / ERYDON_CTM_POM_GRID_WIDTH)
    );
    vec2 targetPhase = mod(phaseXY + repeatDelta, ERYDON_CTM_POM_GRID_WIDTH);
    float targetRecord =
        familyBase + targetPhase.y * ERYDON_CTM_POM_GRID_WIDTH + targetPhase.x;
    if (targetRecord >= erydonCtmPomRecordCount()) return ordinaryUv;

    if (targetRecord != erydonPomLastTargetRecord) {
        vec4 targetBounds = erydonCtmPomReadBoundsUv(targetRecord, vec2(atlasSize));
        erydonPomLastTargetMidpoint = targetBounds.xy + 0.5 * targetBounds.zw;
        erydonPomLastTargetRecord = targetRecord;
    }
    if (all(lessThan(abs(localTile), vec2(16777216.0)))) {
        erydonPomLastLocalTile = localTile;
        erydonPomLastLocalTileValid = true;
    }
    return erydonPomLastTargetMidpoint + (wrapped - 0.5) * vTexCoordAM.pq;
}
#endif
