"""Preserve panel order across GEOS builds without rounding or moving vertices."""
from collections import Counter


def panel_order(generated, previous):
    """Only the first corner and order of otherwise identical panels may vary.

    Call separately for each source face group (material, projection and culling).
    Cyclic rotations preserve winding. Sorting individual corners would not.
    """
    def oriented(face):
        vertices = tuple(tuple(point) for point in face)
        return min(vertices[i:] + vertices[:i] for i in range(len(vertices)))

    if len(generated) == len(previous) and Counter(map(oriented, generated)) == Counter(map(oriented, previous)):
        return previous
    return generated
