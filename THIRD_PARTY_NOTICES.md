# Third-party notices

The current ERYDON primary licence does not replace the terms below or earlier
grants described in `PRIOR-LICENSING.md`.

## Explicit MIT notices

`src/main/java/com/oliver/erydon/client/model/ReloadSpriteHandles.java` carries
an MIT notice, retained unchanged. The development helpers under `src/perf/`
and the optional frame recorder also retain their explicit MIT terms. The
complete original toolkit notice is `src/perf/TOOLKIT_LICENCE.txt`; the previous
ERYDON code grant and complete MIT text are retained in `LICENSE-CODE.md`.

## Cinzel

- Component: Cinzel Regular font
- Version reported by the font: `2.000`
- Designer: Natanael Gama
- Copyright reported by the font: Copyright 2020 The Cinzel Project Authors
  (<https://github.com/NDISCOVER/Cinzel>)
- Repository path: `src/main/resources/assets/erydon/font/cinzel.ttf`
- Source: <https://github.com/NDISCOVER/Cinzel>
- Licence: SIL Open Font License 1.1
- Modification status: no ERYDON modification is documented
- Licence text: `LICENSES/OFL-1.1.txt`

The Portorium logo and emblem also contain rendered Cinzel SemiBold lettering
from the Cinzel Project Authors under SIL OFL 1.1. These branding exports do not
embed an additional font file. See `BRANDING.md` for the marble provenance.

## Indium

Fabric 1.20.1 builds include [Indium 1.0.36](https://modrinth.com/mod/indium/version/nQHYSjxO)
by comp500 as an unmodified nested client mod. Its Apache License 2.0 and
upstream notices remain inside the nested JAR. See the
[Indium source](https://github.com/comp500/Indium).

## Gradle wrapper

- Component: Gradle wrapper
- Version: `8.7`
- Author/project: Gradle
- Repository paths: `gradlew`, `gradlew.bat`, and `gradle/wrapper/`
- Source: <https://github.com/gradle/gradle/tree/v8.7.0>
- Licence: Apache-2.0 plus the notices for components included by Gradle
- Modification status: generated upstream wrapper files; no ERYDON modification
  identified
- Licence and bundled-component notices: `LICENSES/Gradle-8.7-LICENSE.txt`

Build-only dependencies downloaded by Gradle are not copied into this source
repository or nested in the ERYDON JAR unless explicitly listed above.
