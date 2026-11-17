# Stone finish review

Kelastrion, Latmion and Psamatheon use the same Mod Menu finish controls and
shader path as the other 24 stones. Their older Honed specular maps do not
prevent Polished or Ganosis from being selected. The shader raises eligible
stone pixels to the chosen finish while preserving rough grout and metal masks.

| Selection | Stone response |
| --- | --- |
| Honed | Softer reflections using the shared Honed smoothness |
| Polished | Full smoothness with the shader's ordinary reflection response |
| Ganosis | Full smoothness with a 50% reflection floor |

The native maps and the inspected Collection 64x pack retain a baseline
smoothness channel of 175/255 for the three stones. That is above the finish
adapter's 0.68 threshold, so their stone pixels qualify for Polished and Ganosis.
Other stones can retain their own authored maps; the shared shader selects the
finish without replacing textures or polishing rough grout.

Herringbone, Weave and Inlays each support an independent finish override.
**Inherit** follows the stone's selected finish. A mixed-stone Weave belongs to
the first material in its block ID and display name; changing the second
material's settings does not change that block's finish. An explicit pattern
override takes precedence over its owning stone's base finish.

Saved Honed choices remain Honed. The master switch also selects the Honed
baseline while retaining the saved per-stone and pattern choices. Changes to
these preferences require a client restart because the active renderer settings
are captured at startup.

The finish adapter needs a compatible active shader. An unrecognised
Complementary revision now reaches the existing source compatibility checks
instead of being rejected solely because its properties fingerprint changed.
If the required source contracts do not match, the corresponding adaptations
retain native rendering.

Regression coverage checks every eligible authored ERYDON blockstate across all
27 materials, all three base finishes and every inherited or explicit pattern
choice. It also checks every authored Weave against conflicting second-material
preferences. GPU transport coverage feeds both 175/255 and 255/255 source
smoothness through the production finish and reflection code, including mixed
metal coverage, screen-space and world-space reflections, and an intentionally
rough substrate that must stay unpolished.

These checks verify settings, material routing and shader calculations. A final
scene comparison is still needed to judge the visible finish under a particular
shader configuration and lighting setup.
