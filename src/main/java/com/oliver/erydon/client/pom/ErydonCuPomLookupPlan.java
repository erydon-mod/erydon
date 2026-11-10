package com.oliver.erydon.client.pom;

import java.util.ArrayList;
import java.util.List;

/** Validates stitched sprite facts before encoding the active repeat-CTM families. */
public final class ErydonCuPomLookupPlan {
    public record SpritePhase(
            int atlasWidth,
            int atlasHeight,
            int spriteX,
            int spriteY,
            int spriteWidth,
            int spriteHeight
    ) {
        public SpritePhase {
            if (atlasWidth <= 0 || atlasHeight <= 0 || spriteWidth <= 0 || spriteHeight <= 0) {
                throw new IllegalArgumentException("Sprite and atlas dimensions must be positive");
            }
            if (atlasWidth > ErydonCuPomLookupLayout.MAX_ATLAS_DIMENSION
                    || atlasHeight > ErydonCuPomLookupLayout.MAX_ATLAS_DIMENSION) {
                throw new IllegalArgumentException("Atlas dimensions exceed the lookup coverage");
            }
            new ErydonCuPomLookupLayout.SpriteBounds(spriteX, spriteY, spriteWidth, spriteHeight);
            if ((long) spriteX + spriteWidth > atlasWidth
                    || (long) spriteY + spriteHeight > atlasHeight) {
                throw new IllegalArgumentException("Sprite bounds exceed the active atlas");
            }
        }

        ErydonCuPomLookupLayout.SpriteBounds bounds() {
            return new ErydonCuPomLookupLayout.SpriteBounds(spriteX, spriteY, spriteWidth, spriteHeight);
        }
    }

    public record SpriteFamily(String name, List<SpritePhase> phases, boolean tileLocal) {
        public SpriteFamily {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("A CTM family name is required");
            }
            phases = List.copyOf(phases);
        }

        public SpriteFamily(String name, List<SpritePhase> phases) {
            this(name, phases, false);
        }
    }

    public static ErydonCuPomLookupLayout.Encoded buildFamily(List<SpritePhase> phases) {
        return buildFamilies(List.of(new SpriteFamily("test-family", phases)));
    }

    public static ErydonCuPomLookupLayout.Encoded buildFamilies(List<SpriteFamily> families) {
        return buildFamilies(families, List.of());
    }

    static ErydonCuPomLookupLayout.Encoded buildFamilies(List<SpriteFamily> families,
                                                        List<SpritePhase> isolatedSprites) {
        if (families == null || families.isEmpty()) {
            throw new IllegalArgumentException("At least one complete CTM family is required");
        }
        if (families.size() > ErydonCuPomLookupLayout.MAX_FAMILIES) {
            throw new IllegalArgumentException("Too many CTM families: " + families.size());
        }

        SpritePhase atlasReference = requireCompleteFamily(families.get(0)).get(0);
        List<List<ErydonCuPomLookupLayout.SpriteBounds>> boundsByFamily =
                new ArrayList<>(families.size());
        List<Boolean> tileLocalFamilies = new ArrayList<>(families.size());
        for (SpriteFamily family : families) {
            List<SpritePhase> phases = requireCompleteFamily(family);
            SpritePhase familyReference = phases.get(0);
            List<ErydonCuPomLookupLayout.SpriteBounds> bounds = new ArrayList<>(phases.size());
            for (int phase = 0; phase < phases.size(); phase++) {
                SpritePhase sprite = phases.get(phase);
                if (sprite.atlasWidth() != atlasReference.atlasWidth()
                        || sprite.atlasHeight() != atlasReference.atlasHeight()) {
                    throw new IllegalArgumentException(
                            family.name() + " phase " + phase + " reports a different atlas size");
                }
                if (sprite.spriteWidth() != familyReference.spriteWidth()
                        || sprite.spriteHeight() != familyReference.spriteHeight()) {
                    throw new IllegalArgumentException(
                            family.name() + " phase " + phase + " reports a different sprite size");
                }
                bounds.add(sprite.bounds());
            }
            boundsByFamily.add(List.copyOf(bounds));
            tileLocalFamilies.add(family.tileLocal());
        }
        List<ErydonCuPomLookupLayout.SpriteBounds> isolatedBounds = new ArrayList<>(isolatedSprites.size());
        for (SpritePhase sprite : isolatedSprites) {
            if (sprite.atlasWidth() != atlasReference.atlasWidth()
                    || sprite.atlasHeight() != atlasReference.atlasHeight()) {
                throw new IllegalArgumentException("An isolated sprite reports a different atlas size");
            }
            isolatedBounds.add(sprite.bounds());
        }
        return ErydonCuPomLookupLayout.encode(
                atlasReference.atlasWidth(), atlasReference.atlasHeight(), boundsByFamily, tileLocalFamilies,
                isolatedBounds);
    }

    private static List<SpritePhase> requireCompleteFamily(SpriteFamily family) {
        if (family == null) {
            throw new IllegalArgumentException("CTM family must not be null");
        }
        if (family.phases().size() != ErydonCuPomLookupLayout.PHASES_PER_FAMILY) {
            throw new IllegalArgumentException(
                    family.name() + " requires exactly " + ErydonCuPomLookupLayout.PHASES_PER_FAMILY
                            + " stitched phases");
        }
        return family.phases();
    }

    private ErydonCuPomLookupPlan() {
    }
}
