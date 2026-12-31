#!/usr/bin/env python3
"""Report overlapping model faces. Source edits and repair plans are retired.

Vanilla rotations include rescale. Registered raw models use the loader's
element and group transforms, including any existing legacy face offsets.
Unknown raw transforms remain unsupported. Reports are diagnostic only.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import io
import itertools
import json
import math
import sys
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
from typing import Any, Iterable, Iterator, Sequence

from model_geometry_common import (
    ModelAuditError,
    atomic_write_text,
    default_face_uv,
    numeric_vector,
    path_is_within,
)


Vec3 = tuple[float, float, float]
Vec2 = tuple[float, float]

FACE_ORDER = ("north", "south", "west", "east", "down", "up")
FACE_INDEX = {name: index for index, name in enumerate(FACE_ORDER)}

# The broad tier intentionally matches the existing Blockbench resolver.
NEAR_NORMAL_DOT = 0.99995
NEAR_PLANE_TOLERANCE = 1.0e-4
MINIMUM_OVERLAP = 1.0e-8

# Keep near contacts separate from coplanar overlaps.
EXACT_NORMAL_DOT = 1.0 - 1.0e-8
EXACT_PLANE_TOLERANCE = 1.0e-5
FULL_COVERAGE = 1.0 - 1.0e-6

# A coarse normal bucket plus exact checks gives a cheap, safe broad phase.
NORMAL_BUCKET_SIZE = 0.02

SCHEMA_VERSION = 1
RAW_CANONICAL_BLOCK_PREFIX = "src/main/resources/assets/erydon/authoring_models/block/"
REGISTERED_RAW_MODEL_PATHS = (
    "coping/georgian/coping_georgian_flat.json",
    "coping/georgian/coping_georgian_slope.json",
    "coping/georgian/coping_georgian_shallow_lower.json",
    "coping/georgian/coping_georgian_shallow_upper.json",
    "coping/georgian/coping_georgian_steep_lower.json",
    "coping/georgian/coping_georgian_steep_upper.json",
    "coping/georgian_grand/coping_georgian_grand_flat.json",
    "coping/georgian_grand/coping_georgian_grand_slope.json",
    "coping/georgian_grand/coping_georgian_grand_shallow_lower.json",
    "coping/georgian_grand/coping_georgian_grand_shallow_upper.json",
    "coping/georgian_grand/coping_georgian_grand_steep_lower.json",
    "coping/georgian_grand/coping_georgian_grand_steep_upper.json",
    "alcove/alcove_georgian_double_side_left.json",
    "alcove/alcove_georgian_double_side_right.json",
    "alcove/alcove_georgian_double_top_left.json",
    "alcove/alcove_georgian_double_top_right.json",
    "alcove/alcove_georgian_icon.json",
    "alcove/alcove_georgian_single_back.json",
    "alcove/alcove_georgian_base_detail_left.json",
    "alcove/alcove_georgian_base_detail_right.json",
    "alcove/alcove_georgian_middle_detail_left.json",
    "alcove/alcove_georgian_middle_detail_right.json",
    "alcove/alcove_georgian_double_base_detail_left.json",
    "alcove/alcove_georgian_double_base_detail_right.json",
    "alcove/alcove_georgian_double_middle_detail_left.json",
    "alcove/alcove_georgian_double_middle_detail_right.json",
    "alcove/alcove_georgian_triple_base_detail_left.json",
    "alcove/alcove_georgian_triple_base_detail_right.json",
    "alcove/alcove_georgian_triple_middle_detail_left.json",
    "alcove/alcove_georgian_triple_middle_detail_right.json",
    "alcove/alcove_georgian_single_base.json",
    "alcove/alcove_georgian_single_sides.json",
    "alcove/alcove_georgian_single_top.json",
    "alcove/alcove_georgian_triple_side_center.json",
    "alcove/alcove_georgian_triple_side_left.json",
    "alcove/alcove_georgian_triple_side_right.json",
    "alcove/alcove_georgian_triple_top_center.json",
    "alcove/alcove_georgian_triple_top_left.json",
    "alcove/alcove_georgian_triple_top_right.json",
    "alcove/alcove_gothic_double_side_left.json",
    "alcove/alcove_gothic_double_side_right.json",
    "alcove/alcove_gothic_double_top_left.json",
    "alcove/alcove_gothic_double_top_right.json",
    "alcove/alcove_gothic_icon.json",
    "alcove/alcove_gothic_single_back.json",
    "alcove/alcove_gothic_single_base.json",
    "alcove/alcove_gothic_single_sides.json",
    "alcove/alcove_gothic_single_top.json",
    "alcove/alcove_gothic_triple_side_center.json",
    "alcove/alcove_gothic_triple_side_left.json",
    "alcove/alcove_gothic_triple_side_right.json",
    "alcove/alcove_gothic_triple_top_center.json",
    "alcove/alcove_gothic_triple_top_left.json",
    "alcove/alcove_gothic_triple_top_right.json",
    "alcove/alcove_modern_single_back.json",
    "alcove/alcove_modern_single_sides.json",
    "alcove/alcove_modern_single_base.json",
    "alcove/alcove_modern_single_top.json",
    "alcove/alcove_modern_icon.json",
    "alcove/alcove_modern_double_side_left.json",
    "alcove/alcove_modern_double_side_right.json",
    "alcove/alcove_modern_double_top_left.json",
    "alcove/alcove_modern_double_top_right.json",
    "alcove/alcove_modern_triple_side_left.json",
    "alcove/alcove_modern_triple_side_center.json",
    "alcove/alcove_modern_triple_side_right.json",
    "alcove/alcove_modern_triple_top_left.json",
    "alcove/alcove_modern_triple_top_center.json",
    "alcove/alcove_modern_triple_top_right.json",
    "arch/gothic/arch_gothic_corner_large_lower.json",
    "arch/gothic/arch_gothic_corner_large_upper.json",
    "arch/gothic/arch_gothic_corner_medium.json",
    "arch/gothic/arch_gothic_corner_small.json",
    "arch/gothic/arch_gothic_icon.json",
    "arch/gothic/arch_gothic_side_large.json",
    "arch/gothic/arch_gothic_side_medium.json",
    "arch/gothic/arch_gothic_side_small.json",
    "arch/gothic/arch_gothic_top_large.json",
    "arch/romanesque/arch_romanesque_corner_small.json",
    "arch/romanesque/arch_romanesque_corner_medium.json",
    "arch/romanesque/arch_romanesque_corner_large_upper.json",
    "arch/romanesque/arch_romanesque_corner_large_lower.json",
    "arch/romanesque/arch_romanesque_side_small.json",
    "arch/romanesque/arch_romanesque_side_medium.json",
    "arch/romanesque/arch_romanesque_side_large.json",
    "arch/romanesque/arch_romanesque_side_large_lower.json",
    "arch/romanesque/arch_romanesque_side_medium_upper.json",
    "arch/romanesque/arch_romanesque_side_large_upper.json",
    "arch/romanesque/arch_romanesque_side_column.json",
    "arch/romanesque/arch_romanesque_side_column_upper.json",
    "arch/romanesque/arch_romanesque_non_column_side_small.json",
    "arch/romanesque/arch_romanesque_non_column_side_small_base.json",
    "arch/romanesque/arch_romanesque_non_column_side_small_crown.json",
    "arch/romanesque/arch_romanesque_non_column_side_medium.json",
    "arch/romanesque/arch_romanesque_non_column_side_medium_base.json",
    "arch/romanesque/arch_romanesque_non_column_side_medium_crown.json",
    "arch/romanesque/arch_romanesque_non_column_side_large.json",
    "arch/romanesque/arch_romanesque_non_column_side_large_base.json",
    "arch/romanesque/arch_romanesque_non_column_side_large_lower.json",
    "arch/romanesque/arch_romanesque_non_column_side_large_crown.json",
    "arch/romanesque/arch_romanesque_non_column_corner_small.json",
    "arch/romanesque/arch_romanesque_non_column_corner_medium.json",
    "arch/romanesque/arch_romanesque_non_column_corner_large_lower.json",
    "arch/romanesque/arch_romanesque_non_column_corner_large_upper.json",
    "arch/romanesque/arch_romanesque_plinth.json",
    "arch/romanesque/arch_romanesque_top_large.json",
    "arch/romanesque/arch_romanesque_icon.json",
    "arch/georgian/arch_georgian_base_left.json",
    "arch/georgian/arch_georgian_base_right.json",
    "arch/georgian/arch_georgian_middle_left.json",
    "arch/georgian/arch_georgian_middle_right.json",
    "arch/georgian/arch_georgian_width1_top_row0_column0.json",
    "arch/georgian/arch_georgian_width2_top_row0_column0.json",
    "arch/georgian/arch_georgian_width2_top_row0_column1.json",
    "arch/georgian/arch_georgian_width3_top_row0_column0.json",
    "arch/georgian/arch_georgian_width3_top_row0_column1.json",
    "arch/georgian/arch_georgian_width3_top_row0_column2.json",
    "arch/georgian/arch_georgian_width4_top_row0_column0.json",
    "arch/georgian/arch_georgian_width4_top_row0_column1.json",
    "arch/georgian/arch_georgian_width4_top_row0_column2.json",
    "arch/georgian/arch_georgian_width4_top_row0_column3.json",
    "arch/georgian/arch_georgian_width4_top_row1_column0.json",
    "arch/georgian/arch_georgian_width4_top_row1_column1.json",
    "arch/georgian/arch_georgian_width4_top_row1_column2.json",
    "arch/georgian/arch_georgian_width4_top_row1_column3.json",
    "arch/georgian/arch_georgian_width5_top_row0_column0.json",
    "arch/georgian/arch_georgian_width5_top_row0_column1.json",
    "arch/georgian/arch_georgian_width5_top_row0_column2.json",
    "arch/georgian/arch_georgian_width5_top_row0_column3.json",
    "arch/georgian/arch_georgian_width5_top_row0_column4.json",
    "arch/georgian/arch_georgian_width5_top_row1_column0.json",
    "arch/georgian/arch_georgian_width5_top_row1_column1.json",
    "arch/georgian/arch_georgian_width5_top_row1_column2.json",
    "arch/georgian/arch_georgian_width5_top_row1_column3.json",
    "arch/georgian/arch_georgian_width5_top_row1_column4.json",
    "arch/georgian/arch_georgian_width6_top_row0_column0.json",
    "arch/georgian/arch_georgian_width6_top_row0_column1.json",
    "arch/georgian/arch_georgian_width6_top_row0_column2.json",
    "arch/georgian/arch_georgian_width6_top_row0_column3.json",
    "arch/georgian/arch_georgian_width6_top_row0_column4.json",
    "arch/georgian/arch_georgian_width6_top_row0_column5.json",
    "arch/georgian/arch_georgian_width6_top_row1_column0.json",
    "arch/georgian/arch_georgian_width6_top_row1_column1.json",
    "arch/georgian/arch_georgian_width6_top_row1_column2.json",
    "arch/georgian/arch_georgian_width6_top_row1_column3.json",
    "arch/georgian/arch_georgian_width6_top_row1_column4.json",
    "arch/georgian/arch_georgian_width6_top_row1_column5.json",
    "arch/georgian/arch_georgian_width4_short_top_column0.json",
    "arch/georgian/arch_georgian_width4_short_top_column1.json",
    "arch/georgian/arch_georgian_width4_short_top_column2.json",
    "arch/georgian/arch_georgian_width4_short_top_column3.json",
    "arch/georgian/arch_georgian_width5_short_top_column0.json",
    "arch/georgian/arch_georgian_width5_short_top_column1.json",
    "arch/georgian/arch_georgian_width5_short_top_column2.json",
    "arch/georgian/arch_georgian_width5_short_top_column3.json",
    "arch/georgian/arch_georgian_width5_short_top_column4.json",
    "arch/georgian/arch_georgian_width6_short_top_column0.json",
    "arch/georgian/arch_georgian_width6_short_top_column1.json",
    "arch/georgian/arch_georgian_width6_short_top_column2.json",
    "arch/georgian/arch_georgian_width6_short_top_column3.json",
    "arch/georgian/arch_georgian_width6_short_top_column4.json",
    "arch/georgian/arch_georgian_width6_short_top_column5.json",
    "arch/georgian/arch_georgian_icon.json",
    "column/gothic/column_gothic_base.json",
    "column/gothic/column_gothic_capital.json",
    "column/gothic/column_gothic_pillar.json",
    "column/gothic/column_gothic_plinth.json",
    "wall/georgian/wall_georgian_27_lower.json",
    "wall/georgian/wall_georgian_27_lower_onramp.json",
    "wall/georgian/wall_georgian_27_upper.json",
    "wall/georgian/wall_georgian_27_upper_offramp.json",
    "wall/georgian/wall_georgian_45.json",
    "wall/georgian/wall_georgian_45_offramp.json",
    "wall/georgian/wall_georgian_45_onramp.json",
)
RAW_TRANSFORM_SEMANTICS = (
    "element Euler X->Y->Z, then groups innermost->outermost, each Euler X->Y->Z"
)
RAW_LOADER_EPSILON = 0.0005


class UnsupportedGeometry(ValueError):
    """Geometry that this report-only scanner intentionally refuses to infer."""


@dataclass(frozen=True)
class FaceRecord:
    sequence: int
    element_index: int
    face_name: str
    vertices: tuple[Vec3, Vec3, Vec3, Vec3]
    normal: Vec3
    plane_d: float
    area: float
    bounds_min: Vec3
    bounds_max: Vec3
    element: dict[str, Any]
    face: dict[str, Any]


@dataclass(frozen=True)
class RawRotation:
    """One raw-loader Euler transform, stored in degrees like the JSON source."""

    origin: Vec3
    x_degrees: float
    y_degrees: float
    z_degrees: float

    @property
    def identity(self) -> bool:
        return all(
            abs(value) <= RAW_LOADER_EPSILON
            for value in (self.x_degrees, self.y_degrees, self.z_degrees)
        )


def _add(a: Vec3, b: Vec3) -> Vec3:
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


def _sub(a: Vec3, b: Vec3) -> Vec3:
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def _mul(a: Vec3, scalar: float) -> Vec3:
    return (a[0] * scalar, a[1] * scalar, a[2] * scalar)


def _dot(a: Vec3, b: Vec3) -> float:
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def _cross(a: Vec3, b: Vec3) -> Vec3:
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def _length(a: Vec3) -> float:
    return math.sqrt(_dot(a, a))


def _normalize(a: Vec3) -> Vec3:
    length = _length(a)
    if length <= 1.0e-15:
        raise UnsupportedGeometry("degenerate face normal")
    return _mul(a, 1.0 / length)


def _finite_vec(value: Any, label: str) -> Vec3:
    if not isinstance(value, list) or len(value) != 3:
        raise UnsupportedGeometry(f"{label} must be a three-number array")
    try:
        result = tuple(float(component) for component in value)
    except (TypeError, ValueError) as error:
        raise UnsupportedGeometry(f"{label} must contain only numbers") from error
    if not all(math.isfinite(component) for component in result):
        raise UnsupportedGeometry(f"{label} contains a non-finite number")
    return result  # type: ignore[return-value]


def _rotate_axis(vector: Vec3, axis: str, angle_radians: float) -> Vec3:
    x, y, z = vector
    cosine = math.cos(angle_radians)
    sine = math.sin(angle_radians)
    if axis == "x":
        return (x, y * cosine - z * sine, y * sine + z * cosine)
    if axis == "y":
        return (x * cosine + z * sine, y, -x * sine + z * cosine)
    if axis == "z":
        return (x * cosine - y * sine, x * sine + y * cosine, z)
    raise UnsupportedGeometry(f"unsupported vanilla rotation axis {axis!r}")


def _parse_vanilla_rotation(rotation: Any) -> tuple[str, float, Vec3, bool] | None:
    if rotation is None:
        return None
    if not isinstance(rotation, dict):
        raise UnsupportedGeometry("raw Euler/array rotation is unsupported")
    if any(key in rotation for key in ("x", "y", "z", "angles")):
        raise UnsupportedGeometry("raw Euler rotation is unsupported")
    angle_value = rotation.get("angle")
    if isinstance(angle_value, list):
        raise UnsupportedGeometry("raw Euler angle array is unsupported")
    axis = rotation.get("axis")
    if axis not in ("x", "y", "z"):
        raise UnsupportedGeometry("rotation must contain a vanilla x/y/z axis")
    try:
        angle = float(angle_value)
    except (TypeError, ValueError) as error:
        raise UnsupportedGeometry("rotation angle must be a number") from error
    if not math.isfinite(angle):
        raise UnsupportedGeometry("rotation angle is non-finite")
    origin = _finite_vec(rotation.get("origin", [8.0, 8.0, 8.0]), "rotation origin")
    rescale = rotation.get("rescale", False)
    if not isinstance(rescale, bool):
        raise UnsupportedGeometry("rotation rescale must be boolean")
    return axis, math.radians(angle), origin, rescale


def _transform_vertex(vertex: Vec3, rotation: tuple[str, float, Vec3, bool] | None) -> Vec3:
    if rotation is None:
        return vertex
    axis, angle, origin, rescale = rotation
    local = _sub(vertex, origin)
    if rescale:
        cosine = abs(math.cos(angle))
        if cosine <= 1.0e-8:
            raise UnsupportedGeometry("rescale is undefined at a 90-degree rotation")
        scale = 1.0 / cosine
        if axis == "x":
            local = (local[0], local[1] * scale, local[2] * scale)
        elif axis == "y":
            local = (local[0] * scale, local[1], local[2] * scale)
        else:
            local = (local[0] * scale, local[1] * scale, local[2])
    return _add(_rotate_axis(local, axis, angle), origin)


def _raw_vector3(value: Any, label: str, default: Vec3 | None = None) -> Vec3:
    """Mirror the raw loader's vector3/vector3OrDefault helpers.

    Gson accepts arrays with trailing values and consumes the first three, so
    this parser deliberately does the same instead of using the stricter
    vanilla-model vector helper.
    """

    if value is None and default is not None:
        return default
    if not isinstance(value, list) or len(value) < 3:
        raise UnsupportedGeometry(f"{label} must contain at least three numbers")
    try:
        result = tuple(float(value[index]) for index in range(3))
    except (TypeError, ValueError) as error:
        raise UnsupportedGeometry(f"{label} must contain only numbers") from error
    if not all(math.isfinite(component) for component in result):
        raise UnsupportedGeometry(f"{label} contains a non-finite number")
    return result  # type: ignore[return-value]


def _raw_number_or_zero(value: Any) -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return 0.0
    result = float(value)
    if not math.isfinite(result):
        raise UnsupportedGeometry("raw Euler rotation contains a non-finite number")
    return result


def _parse_raw_rotation(value: Any, default_origin: Vec3) -> RawRotation:
    """Parse every rotation spelling accepted by ErydonRawModelLoadingPlugin."""

    if value is None:
        return RawRotation((8.0, 8.0, 8.0), 0.0, 0.0, 0.0)
    if isinstance(value, list):
        angles = _raw_vector3(value, "raw rotation")
        return RawRotation(default_origin, *angles)
    if not isinstance(value, dict):
        # RawRotation.parse returns NONE for non-object/non-array values.
        return RawRotation((8.0, 8.0, 8.0), 0.0, 0.0, 0.0)

    origin = _raw_vector3(value.get("origin"), "raw rotation origin", default_origin)
    if isinstance(value.get("angles"), list):
        angles = _raw_vector3(value["angles"], "raw rotation angles")
        return RawRotation(origin, *angles)
    if isinstance(value.get("angle"), list):
        angles = _raw_vector3(value["angle"], "raw rotation angle")
        return RawRotation(origin, *angles)
    if any(
        isinstance(value.get(axis), (int, float))
        and not isinstance(value.get(axis), bool)
        for axis in ("x", "y", "z")
    ):
        return RawRotation(
            origin,
            _raw_number_or_zero(value.get("x")),
            _raw_number_or_zero(value.get("y")),
            _raw_number_or_zero(value.get("z")),
        )
    if "axis" in value and "angle" in value:
        axis = value.get("axis")
        angle = value.get("angle")
        if axis not in ("x", "y", "z"):
            return RawRotation((8.0, 8.0, 8.0), 0.0, 0.0, 0.0)
        if isinstance(angle, bool) or not isinstance(angle, (int, float)):
            raise UnsupportedGeometry("raw axis rotation angle must be a number")
        numeric_angle = float(angle)
        if not math.isfinite(numeric_angle):
            raise UnsupportedGeometry("raw axis rotation angle is non-finite")
        angles = {
            "x": (numeric_angle, 0.0, 0.0),
            "y": (0.0, numeric_angle, 0.0),
            "z": (0.0, 0.0, numeric_angle),
        }[axis]
        return RawRotation(origin, *angles)
    return RawRotation((8.0, 8.0, 8.0), 0.0, 0.0, 0.0)


def _transform_raw_rotation(vertex: Vec3, rotation: RawRotation) -> Vec3:
    if rotation.identity:
        return vertex
    transformed = _sub(vertex, rotation.origin)
    # These checks intentionally use the Java loader's EPSILON against radians.
    # Although unusual, matching it avoids a scanner/runtime semantic split.
    for axis, degrees in (
        ("x", rotation.x_degrees),
        ("y", rotation.y_degrees),
        ("z", rotation.z_degrees),
    ):
        radians = math.radians(degrees)
        if abs(radians) > RAW_LOADER_EPSILON:
            transformed = _rotate_axis(transformed, axis, radians)
    return _add(transformed, rotation.origin)


def _transform_raw_vertex(vertex: Vec3, rotations: Sequence[RawRotation]) -> Vec3:
    transformed = vertex
    for rotation in rotations:
        transformed = _transform_raw_rotation(transformed, rotation)
    return transformed


def _raw_group_state(
    document: dict[str, Any], element_count: int
) -> tuple[dict[int, tuple[RawRotation, ...]], dict[str, Any]]:
    """Collect raw group transforms and a stable membership lock.

    The traversal intentionally mirrors collectGroupRotations in the Java
    loader.  Rotation chains are accumulated outer-to-inner while walking and
    reversed when attached to an element, yielding innermost-to-outermost.
    Primitive indices at the top level are Blockbench outliner entries and are
    ignored by the loader, so they are recorded but receive no group transform.
    """

    groups = document.get("groups")
    if groups is None:
        groups = []
    if not isinstance(groups, list):
        raise UnsupportedGeometry("raw groups must be an array")

    rotations_by_element: dict[int, list[RawRotation]] = {}
    memberships: dict[int, list[str]] = {}
    top_level_elements: list[int] = []

    def numeric_index(value: Any, label: str) -> int:
        if isinstance(value, bool) or not isinstance(value, (int, float)):
            raise UnsupportedGeometry(f"{label} must be a numeric element index")
        numeric = float(value)
        if not math.isfinite(numeric):
            raise UnsupportedGeometry(f"{label} is non-finite")
        # Gson's getAsInt truncates numeric primitives toward zero.
        index = int(numeric)
        if index < 0 or index >= element_count:
            raise UnsupportedGeometry(f"{label} is outside the element array: {index}")
        return index

    def visit(
        group: dict[str, Any],
        inherited: tuple[RawRotation, ...],
        path: str,
    ) -> None:
        default_origin = _raw_vector3(
            group.get("origin"), "raw group origin", (8.0, 8.0, 8.0)
        )
        group_rotation = _parse_raw_rotation(group.get("rotation"), default_origin)
        accumulated = inherited
        if not group_rotation.identity:
            accumulated = inherited + (group_rotation,)
        children = group.get("children")
        if children is None:
            return
        if not isinstance(children, list):
            raise UnsupportedGeometry(f"raw group children must be an array at {path}")
        for child_offset, child in enumerate(children):
            child_path = f"{path}/children/{child_offset}"
            if isinstance(child, (int, float)) and not isinstance(child, bool):
                index = numeric_index(child, child_path)
                memberships.setdefault(index, []).append(path)
                if accumulated:
                    rotations_by_element.setdefault(index, []).extend(reversed(accumulated))
            elif isinstance(child, dict):
                visit(child, accumulated, child_path)
            # Java ignores other primitive/null children.

    for group_offset, group in enumerate(groups):
        path = f"/groups/{group_offset}"
        if isinstance(group, dict):
            visit(group, (), path)
        elif isinstance(group, (int, float)) and not isinstance(group, bool):
            top_level_elements.append(numeric_index(group, path))
        # Java ignores other top-level values.

    membership_payload = {
        "memberships": {
            str(index): paths for index, paths in sorted(memberships.items())
        },
        "topLevelElementsIgnoredByGroupCollector": top_level_elements,
    }
    membership_sha = hashlib.sha256(
        json.dumps(
            membership_payload,
            sort_keys=True,
            separators=(",", ":"),
            ensure_ascii=False,
        ).encode("utf-8")
    ).hexdigest()
    metadata = {
        "transformSemantics": RAW_TRANSFORM_SEMANTICS,
        "groupMembershipSha256": membership_sha,
        "groupedElementReferences": sum(len(paths) for paths in memberships.values()),
        "topLevelElementReferences": len(top_level_elements),
    }
    return (
        {index: tuple(rotations) for index, rotations in rotations_by_element.items()},
        metadata,
    )


def _local_face_vertices(start: Vec3, end: Vec3, face_name: str) -> tuple[Vec3, Vec3, Vec3, Vec3]:
    x1, y1, z1 = start
    x2, y2, z2 = end
    # Winding is outward-facing.  It is used to distinguish same-facing
    # overlaps from ordinary opposite-facing internal contacts.
    vertices: dict[str, tuple[Vec3, Vec3, Vec3, Vec3]] = {
        "north": ((x2, y1, z1), (x1, y1, z1), (x1, y2, z1), (x2, y2, z1)),
        "south": ((x1, y1, z2), (x2, y1, z2), (x2, y2, z2), (x1, y2, z2)),
        "west": ((x1, y1, z1), (x1, y1, z2), (x1, y2, z2), (x1, y2, z1)),
        "east": ((x2, y1, z2), (x2, y1, z1), (x2, y2, z1), (x2, y2, z2)),
        "down": ((x1, y1, z1), (x2, y1, z1), (x2, y1, z2), (x1, y1, z2)),
        "up": ((x1, y2, z2), (x2, y2, z2), (x2, y2, z1), (x1, y2, z1)),
    }
    return vertices[face_name]


def _triangle_area(a: Vec3, b: Vec3, c: Vec3) -> float:
    return _length(_cross(_sub(b, a), _sub(c, a))) * 0.5


def _raw_face_vertices(start: Vec3, end: Vec3, face_name: str, face: dict[str, Any]) -> tuple[Vec3, ...]:
    if "erydon_vertices" not in face:
        return _local_face_vertices(start, end, face_name)
    values = face["erydon_vertices"]
    if not isinstance(values, list) or len(values) != 4:
        raise UnsupportedGeometry("erydon_vertices must contain exactly 4 finite XYZ arrays")
    vertices: list[Vec3] = []
    for value in values:
        if (
            not isinstance(value, list)
            or len(value) != 3
            or any(isinstance(component, bool) or not isinstance(component, (int, float)) for component in value)
        ):
            raise UnsupportedGeometry("erydon_vertices must contain exactly 4 finite XYZ arrays")
        try:
            vertex = tuple(float(component) for component in value)
        except (OverflowError, ValueError) as error:
            raise UnsupportedGeometry("erydon_vertices must contain exactly 4 finite XYZ arrays") from error
        if any(not math.isfinite(component) or abs(component) > 3.4028236e38 for component in vertex):
            raise UnsupportedGeometry("erydon_vertices must contain exactly 4 finite XYZ arrays")
        vertices.append(vertex)  # type: ignore[arg-type]
    return tuple(vertices)


def _quad_area(vertices: Sequence[Vec3]) -> float:
    return _triangle_area(vertices[0], vertices[1], vertices[2]) + _triangle_area(
        vertices[0], vertices[2], vertices[3]
    )


def _bounds(vertices: Sequence[Vec3]) -> tuple[Vec3, Vec3]:
    return (
        tuple(min(vertex[axis] for vertex in vertices) for axis in range(3)),
        tuple(max(vertex[axis] for vertex in vertices) for axis in range(3)),
    )  # type: ignore[return-value]


def _raw_normal_offset(face: dict[str, Any]) -> float:
    value = face.get("erydon_normal_offset", 0.0)
    if (
        isinstance(value, bool)
        or not isinstance(value, (int, float))
        or not 0.0 <= value <= 0.05
        or not math.isfinite(value)
    ):
        raise UnsupportedGeometry("erydon_normal_offset must be a finite number from 0 to 0.05")
    return float(value)


def _offset_raw_face_vertices(vertices: Sequence[Vec3], offset: float) -> tuple[Vec3, ...]:
    if offset == 0.0:
        return tuple(vertices)
    normal = _cross(_sub(vertices[1], vertices[0]), _sub(vertices[2], vertices[0]))
    length = _length(normal)
    if not math.isfinite(length) or length <= 0.0:
        return tuple(vertices)
    delta = _mul(normal, offset / length)
    return tuple(_add(vertex, delta) for vertex in vertices)


def _build_faces(
    elements: list[Any],
    *,
    raw_group_rotations: dict[int, tuple[RawRotation, ...]] | None = None,
) -> tuple[list[FaceRecord], list[dict[str, Any]]]:
    records: list[FaceRecord] = []
    unsupported: list[dict[str, Any]] = []
    sequence = 0
    for element_index, raw_element in enumerate(elements):
        if not isinstance(raw_element, dict):
            unsupported.append({"element": element_index, "reason": "element is not an object"})
            continue
        try:
            if raw_group_rotations is None:
                start = _finite_vec(raw_element.get("from"), "from")
                end = _finite_vec(raw_element.get("to"), "to")
            else:
                start = _raw_vector3(raw_element.get("from"), "raw from")
                end = _raw_vector3(raw_element.get("to"), "raw to")
            if any(start[axis] > end[axis] for axis in range(3)):
                raise UnsupportedGeometry("inverted element bounds are unsupported")
            zero_thickness = any(
                abs(start[axis] - end[axis]) <= 1.0e-12 for axis in range(3)
            )
            if zero_thickness:
                # Minecraft can still bake the non-degenerate faces of a flat
                # element.  Include those in the report, but fail closed for
                # the completeness of this model’s diagnostics.
                unsupported.append(
                    {"element": element_index, "reason": "zero-thickness element is unsupported"}
                )
            if raw_group_rotations is None:
                rotation = _parse_vanilla_rotation(raw_element.get("rotation"))
                raw_rotations: tuple[RawRotation, ...] | None = None
            else:
                default_origin = _raw_vector3(
                    raw_element.get("origin"),
                    "raw element origin",
                    (8.0, 8.0, 8.0),
                )
                element_rotation = _parse_raw_rotation(
                    raw_element.get("rotation"), default_origin
                )
                raw_rotations = (
                    (() if element_rotation.identity else (element_rotation,))
                    + raw_group_rotations.get(element_index, ())
                )
                rotation = None
        except UnsupportedGeometry as error:
            unsupported.append({"element": element_index, "reason": str(error)})
            continue

        raw_faces = raw_element.get("faces", {})
        if not isinstance(raw_faces, dict):
            unsupported.append({"element": element_index, "reason": "faces is not an object"})
            continue
        for face_name in FACE_ORDER:
            if face_name not in raw_faces:
                continue
            raw_face = raw_faces[face_name]
            if raw_face is None:
                continue
            if not isinstance(raw_face, dict):
                unsupported.append(
                    {"element": element_index, "face": face_name, "reason": "face is not an object"}
                )
                continue
            if (
                raw_group_rotations is not None
                and "erydon_cull_boundary_override" in raw_face
                and not isinstance(raw_face["erydon_cull_boundary_override"], bool)
            ):
                unsupported.append(
                    {
                        "element": element_index,
                        "face": face_name,
                        "reason": "erydon_cull_boundary_override must be boolean",
                    }
                )
                continue
            if raw_group_rotations is None and raw_face.get("texture", object()) is None:
                continue
            try:
                normal_offset = _raw_normal_offset(raw_face) if raw_rotations is not None else 0.0
                local_vertices = (
                    _raw_face_vertices(start, end, face_name, raw_face)
                    if raw_rotations is not None else _local_face_vertices(start, end, face_name)
                )
                if raw_rotations is None:
                    vertices = tuple(
                        _transform_vertex(vertex, rotation) for vertex in local_vertices
                    )
                else:
                    vertices = tuple(
                        _transform_raw_vertex(vertex, raw_rotations)
                        for vertex in local_vertices
                    )
                    vertices = _offset_raw_face_vertices(vertices, normal_offset)
                first_edge = _sub(vertices[1], vertices[0])
                second_edge = _sub(vertices[2], vertices[0])
                normal = _normalize(_cross(first_edge, second_edge))
                area = _quad_area(vertices)
                if not math.isfinite(area) or area <= 1.0e-12:
                    # Expected for the collapsed faces of a flat element.  It
                    # is already tagged unsupported above and has no drawable
                    # polygon to compare.
                    if zero_thickness:
                        continue
                    raise UnsupportedGeometry("face has zero or non-finite area")
                bounds_min, bounds_max = _bounds(vertices)
            except UnsupportedGeometry as error:
                unsupported.append(
                    {"element": element_index, "face": face_name, "reason": str(error)}
                )
                continue
            records.append(
                FaceRecord(
                    sequence=sequence,
                    element_index=element_index,
                    face_name=face_name,
                    vertices=vertices,  # type: ignore[arg-type]
                    normal=normal,
                    plane_d=_dot(normal, vertices[0]),
                    area=area,
                    bounds_min=bounds_min,
                    bounds_max=bounds_max,
                    element=raw_element,
                    face=raw_face,
                )
            )
            sequence += 1
    return records, unsupported


def _signed_area_2d(polygon: Sequence[Vec2]) -> float:
    return 0.5 * sum(
        polygon[index][0] * polygon[(index + 1) % len(polygon)][1]
        - polygon[(index + 1) % len(polygon)][0] * polygon[index][1]
        for index in range(len(polygon))
    )


def _cross_2d(a: Vec2, b: Vec2, c: Vec2) -> float:
    return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])


def _line_intersection(start: Vec2, end: Vec2, clip_a: Vec2, clip_b: Vec2) -> Vec2:
    ray_x, ray_y = end[0] - start[0], end[1] - start[1]
    side_x, side_y = clip_b[0] - clip_a[0], clip_b[1] - clip_a[1]
    denominator = ray_x * side_y - ray_y * side_x
    if abs(denominator) <= 1.0e-15:
        return end
    distance = ((clip_a[0] - start[0]) * side_y - (clip_a[1] - start[1]) * side_x) / denominator
    return (start[0] + distance * ray_x, start[1] + distance * ray_y)


def _clip_convex(subject: Sequence[Vec2], clip_polygon: Sequence[Vec2]) -> list[Vec2]:
    clip = list(clip_polygon)
    if _signed_area_2d(clip) < 0.0:
        clip.reverse()
    output = list(subject)
    for index, clip_a in enumerate(clip):
        clip_b = clip[(index + 1) % len(clip)]
        input_polygon = output
        output = []
        if not input_polygon:
            break
        start = input_polygon[-1]
        for end in input_polygon:
            end_inside = _cross_2d(clip_a, clip_b, end) >= -1.0e-10
            start_inside = _cross_2d(clip_a, clip_b, start) >= -1.0e-10
            if end_inside:
                if not start_inside:
                    output.append(_line_intersection(start, end, clip_a, clip_b))
                output.append(end)
            elif start_inside:
                output.append(_line_intersection(start, end, clip_a, clip_b))
            start = end
    return output


def _overlap_area(first: FaceRecord, second: FaceRecord) -> float:
    origin = first.vertices[0]
    axis_u = _normalize(_sub(first.vertices[1], origin))
    axis_v = _normalize(_cross(first.normal, axis_u))

    def project(vertices: Sequence[Vec3]) -> list[Vec2]:
        return [
            (_dot(_sub(vertex, origin), axis_u), _dot(_sub(vertex, origin), axis_v))
            for vertex in vertices
        ]

    intersection = _clip_convex(project(first.vertices), project(second.vertices))
    return abs(_signed_area_2d(intersection)) if len(intersection) >= 3 else 0.0


def _canonical_plane(face: FaceRecord) -> tuple[Vec3, float]:
    normal = face.normal
    plane_d = face.plane_d
    dominant = max(range(3), key=lambda axis: abs(normal[axis]))
    if normal[dominant] < 0.0:
        normal = _mul(normal, -1.0)
        plane_d = -plane_d
    return normal, plane_d


def _bucket_key(face: FaceRecord, *, opposite: bool = False) -> tuple[int, int, int, int]:
    normal, plane_d = _canonical_plane(face)
    if opposite:
        normal = _mul(normal, -1.0)
        plane_d = -plane_d
    return (
        math.floor(normal[0] / NORMAL_BUCKET_SIZE),
        math.floor(normal[1] / NORMAL_BUCKET_SIZE),
        math.floor(normal[2] / NORMAL_BUCKET_SIZE),
        math.floor(plane_d / NEAR_PLANE_TOLERANCE),
    )


def _broad_phase_pairs(faces: Sequence[FaceRecord]) -> Iterator[tuple[FaceRecord, FaceRecord]]:
    buckets: dict[tuple[int, int, int, int], list[FaceRecord]] = {}
    for face in faces:
        stored_key = _bucket_key(face)
        seen: set[int] = set()
        # Near-tied dominant axes can give the same plane opposite canonical
        # signs, including from platform-specific rounding at 45 degrees.
        # Probe both continuous plane orientations; negating integer bins is
        # incorrect at floor boundaries. Exact pair checks remain unchanged.
        for normal_x, normal_y, normal_z, plane_bin in (
            stored_key, _bucket_key(face, opposite=True)
        ):
            for delta_x, delta_y, delta_z in itertools.product((-1, 0, 1), repeat=3):
                for delta_plane in (-1, 0, 1):
                    key = (
                        normal_x + delta_x,
                        normal_y + delta_y,
                        normal_z + delta_z,
                        plane_bin + delta_plane,
                    )
                    for other in buckets.get(key, ()):
                        if other.sequence in seen:
                            continue
                        seen.add(other.sequence)
                        yield other, face
        buckets.setdefault(stored_key, []).append(face)


def _boxes_overlap(first: FaceRecord, second: FaceRecord) -> bool:
    return not any(
        first.bounds_max[axis] + NEAR_PLANE_TOLERANCE < second.bounds_min[axis]
        or second.bounds_max[axis] + NEAR_PLANE_TOLERANCE < first.bounds_min[axis]
        for axis in range(3)
    )


def _semantic_duplicate(first: FaceRecord, second: FaceRecord) -> bool:
    if first.face_name != second.face_name or first.face != second.face:
        return False

    def element_signature(element: dict[str, Any]) -> dict[str, Any]:
        # Name and the other faces do not alter this face.  Everything else is
        # retained so editor/export metadata cannot accidentally be assumed
        # render-identical.
        return {key: value for key, value in element.items() if key not in ("name", "faces")}

    return element_signature(first.element) == element_signature(second.element)


def _stable_id(
    relative_path: str,
    first: FaceRecord,
    second: FaceRecord,
    orientation: str,
    overlap_class: str,
) -> str:
    identity = "\0".join(
        (
            relative_path,
            f"{first.element_index}:{first.face_name}",
            f"{second.element_index}:{second.face_name}",
            orientation,
            overlap_class,
        )
    )
    return "zf-" + hashlib.sha256(identity.encode("utf-8")).hexdigest()[:20]


def _inspect_pair(
    first: FaceRecord,
    second: FaceRecord,
    relative_path: str,
    source_sha256: str,
    geometry_supported: bool,
) -> dict[str, Any] | None:
    if first.element_index == second.element_index or not _boxes_overlap(first, second):
        return None
    normal_dot = _dot(first.normal, second.normal)
    absolute_dot = abs(normal_dot)
    if absolute_dot < NEAR_NORMAL_DOT:
        return None

    aligned_second_d = second.plane_d if normal_dot >= 0.0 else -second.plane_d
    nominal_plane_gap = abs(first.plane_d - aligned_second_d)
    if nominal_plane_gap > NEAR_PLANE_TOLERANCE:
        return None
    plane_error = max(
        max(abs(_dot(first.normal, vertex) - first.plane_d) for vertex in second.vertices),
        max(abs(_dot(second.normal, vertex) - second.plane_d) for vertex in first.vertices),
    )
    if plane_error > NEAR_PLANE_TOLERANCE:
        return None

    overlap_area = _overlap_area(first, second)
    if overlap_area <= MINIMUM_OVERLAP:
        return None
    coverage_first = min(1.0, overlap_area / first.area)
    coverage_second = min(1.0, overlap_area / second.area)
    exact_plane = absolute_dot >= EXACT_NORMAL_DOT and plane_error <= EXACT_PLANE_TOLERANCE
    if not exact_plane:
        overlap_class = "near"
    elif coverage_first >= FULL_COVERAGE and coverage_second >= FULL_COVERAGE:
        overlap_class = "exact"
    elif coverage_first >= FULL_COVERAGE or coverage_second >= FULL_COVERAGE:
        overlap_class = "contained"
    else:
        overlap_class = "partial"

    orientation = "same" if normal_dot >= 0.0 else "opposite"
    identical_render_duplicate = (
        orientation == "same"
        and overlap_class == "exact"
        and _semantic_duplicate(first, second)
    )
    # Preserve the report schema for existing consumers, including empty
    # recommendation fields. A duplicate is evidence, never an edit request.
    repair_classification = "REPORT_ONLY" if geometry_supported else "UNSUPPORTED"
    if not geometry_supported:
        reason = "model contains unsupported geometry"
    elif orientation == "opposite":
        reason = "opposite-facing contact may be an intentional internal boundary"
    elif identical_render_duplicate:
        reason = "literal duplicate same-facing element face with identical render metadata"
    elif not exact_plane:
        reason = "near contact on distinct planes"
    else:
        reason = "overlap is not a literal identical-render duplicate"

    finding_id = _stable_id(
        relative_path, first, second, orientation, overlap_class
    )
    return {
        "finding_id": finding_id,
        "candidate_id": None,
        "repair_classification": repair_classification,
        "reason": reason,
        "orientation": orientation,
        "overlap_class": overlap_class,
        "plane_quality": "exact" if exact_plane else "near",
        "normal_dot": normal_dot,
        "nominal_plane_gap": nominal_plane_gap,
        "maximum_plane_error": plane_error,
        "overlap_area": overlap_area,
        "coverage_a": coverage_first,
        "coverage_b": coverage_second,
        "a": {"element": first.element_index, "face": first.face_name, "area": first.area},
        "b": {"element": second.element_index, "face": second.face_name, "area": second.area},
        "proposed_action": None,
    }


def _relative_path(path: Path, base: Path) -> str:
    try:
        return path.resolve().relative_to(base.resolve()).as_posix()
    except ValueError:
        return path.resolve().as_posix()


def scan_model_document(
    document: dict[str, Any],
    *,
    relative_path: str,
    source_sha256: str,
    raw_authoring: bool = False,
    enable_raw_transforms: bool = False,
) -> dict[str, Any]:
    elements = document.get("elements")
    if not isinstance(elements, list):
        return {
            "path": relative_path,
            "sha256": source_sha256,
            "status": "no_geometry",
            "repair_eligible": False,
            "unsupported": [],
            "elements": 0,
            "faces": 0,
            "findings": [],
        }

    raw_metadata: dict[str, Any] | None = None
    if raw_authoring and enable_raw_transforms:
        try:
            raw_group_rotations, raw_metadata = _raw_group_state(document, len(elements))
            faces, unsupported = _build_faces(
                elements, raw_group_rotations=raw_group_rotations
            )
        except UnsupportedGeometry as error:
            faces = []
            unsupported = [{"reason": str(error)}]
    else:
        faces, unsupported = _build_faces(elements)
    if raw_authoring and not enable_raw_transforms:
        unsupported.insert(0, {"reason": "raw authoring models are report-only"})
    geometry_supported = not unsupported and (not raw_authoring or enable_raw_transforms)
    findings: list[dict[str, Any]] = []
    for first, second in _broad_phase_pairs(faces):
        finding = _inspect_pair(
            first, second, relative_path, source_sha256, geometry_supported
        )
        if finding is not None:
            findings.append(finding)
    findings.sort(key=lambda finding: finding["finding_id"])
    result = {
        "path": relative_path,
        "sha256": source_sha256,
        "status": "unsupported" if unsupported else "scanned",
        "repair_eligible": False,
        "unsupported": unsupported,
        "elements": len(elements),
        "faces": len(faces),
        "findings": findings,
    }
    if raw_metadata is not None:
        result["rawAuthoring"] = raw_metadata
    return result


def scan_model_file(path: Path, *, base: Path) -> dict[str, Any]:
    relative_path = _relative_path(path, base)
    try:
        source = path.read_bytes()
    except OSError as error:
        return {
            "path": relative_path,
            "sha256": None,
            "status": "read_error",
            "repair_eligible": False,
            "unsupported": [{"reason": str(error)}],
            "elements": 0,
            "faces": 0,
            "findings": [],
        }
    source_sha256 = hashlib.sha256(source).hexdigest()
    try:
        document = json.loads(source.decode("utf-8-sig"))
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        return {
            "path": relative_path,
            "sha256": source_sha256,
            "status": "parse_error",
            "repair_eligible": False,
            "unsupported": [{"reason": str(error)}],
            "elements": 0,
            "faces": 0,
            "findings": [],
        }
    if not isinstance(document, dict):
        return {
            "path": relative_path,
            "sha256": source_sha256,
            "status": "parse_error",
            "repair_eligible": False,
            "unsupported": [{"reason": "model root is not an object"}],
            "elements": 0,
            "faces": 0,
            "findings": [],
        }
    lowered_parts = tuple(part.lower() for part in path.parts)
    raw_authoring = "authoring_models" in lowered_parts
    registered_raw = False
    if raw_authoring:
        for index in range(len(lowered_parts) - 1):
            if lowered_parts[index : index + 2] != ("authoring_models", "block"):
                continue
            raw_relative = PurePosixPath(*path.parts[index + 2 :]).as_posix()
            registered_raw = raw_relative in REGISTERED_RAW_MODEL_PATHS
            break
    return scan_model_document(
        document,
        relative_path=relative_path,
        source_sha256=source_sha256,
        raw_authoring=raw_authoring,
        enable_raw_transforms=registered_raw,
    )


def discover_model_files(roots: Iterable[Path], maximum_files: int | None = None) -> list[Path]:
    if maximum_files is not None and maximum_files <= 0:
        raise ModelAuditError("--max-files must be a positive integer")
    discovered: set[Path] = set()
    for root in roots:
        resolved = root.resolve()
        if not resolved.exists():
            raise ModelAuditError(f"Audit root does not exist: {resolved}")
        if resolved.is_file() and resolved.suffix.lower() == ".json":
            discovered.add(resolved)
        elif resolved.is_dir():
            discovered.update(path.resolve() for path in resolved.rglob("*.json") if path.is_file())
        else:
            raise ModelAuditError(f"Audit root must be a JSON file or directory: {resolved}")
    ordered = sorted(discovered, key=lambda path: path.as_posix().lower())
    return ordered[:maximum_files] if maximum_files is not None else ordered


def validate_report_destinations(report_paths: Sequence[Path], roots: Sequence[Path]) -> None:
    """Prevent reports from replacing, or being placed among, audited sources."""

    resolved_reports = [path.resolve() for path in report_paths]
    if len(set(resolved_reports)) != len(resolved_reports):
        raise ModelAuditError("JSON and CSV report destinations must be different files")
    resolved_roots = [path.resolve() for path in roots]
    for report in resolved_reports:
        # A narrow scan must not be able to overwrite another model, its
        # authoring source or a compiled plan through a report argument.
        directories = tuple(part.casefold() for part in report.parent.parts)
        if ({"authoring", "models", "authoring_models", "meshes", "blockstates", "synapheia"}.intersection(directories)
                or any(pair in {("resources", "assets"), ("tools", "validation")}
                       for pair in zip(directories, directories[1:]))
                or report.suffix.lower() == ".bbmodel"):
            raise ModelAuditError(f"Report destination is in a model source tree: {report}")
        for root in resolved_roots:
            if root.is_file() and report == root:
                raise ModelAuditError(f"Report destination equals an audited source file: {report}")
            if root.is_dir() and path_is_within(report, root):
                raise ModelAuditError(f"Report destination is inside an audited source root: {report}")


def _summary(models: Sequence[dict[str, Any]]) -> dict[str, Any]:
    findings = [finding for model in models for finding in model["findings"]]
    by_orientation: dict[str, int] = {}
    by_overlap_class: dict[str, int] = {}
    by_repair_classification: dict[str, int] = {}
    for finding in findings:
        for target, key in (
            (by_orientation, "orientation"),
            (by_overlap_class, "overlap_class"),
            (by_repair_classification, "repair_classification"),
        ):
            value = finding[key]
            target[value] = target.get(value, 0) + 1
    return {
        "files": len(models),
        "files_with_geometry": sum(model["status"] != "no_geometry" for model in models),
        "files_with_findings": sum(bool(model["findings"]) for model in models),
        "unsupported_files": sum(model["status"] == "unsupported" for model in models),
        "parse_or_read_errors": sum(model["status"] in ("parse_error", "read_error") for model in models),
        "elements": sum(model["elements"] for model in models),
        "faces": sum(model["faces"] for model in models),
        "findings": len(findings),
        "auto_candidates": 0,
        "by_orientation": dict(sorted(by_orientation.items())),
        "by_overlap_class": dict(sorted(by_overlap_class.items())),
        "by_repair_classification": dict(sorted(by_repair_classification.items())),
    }


def build_report(models: Sequence[dict[str, Any]], roots: Sequence[Path], base: Path) -> dict[str, Any]:
    return {
        "schema_version": SCHEMA_VERSION,
        "mode": "report-only",
        "sourceWrites": False,
        "notice": "Read-only. Inspect final assembled faces before changing any source.",
        "policy": {
            "rawTransforms": (
                f"The {len(REGISTERED_RAW_MODEL_PATHS)} registered raw-authoring models use "
                "loader-matched element Euler and "
                "nested-group transforms in the ordinary audit; unregistered raw files remain "
                "fail-closed and report-only."
            ),
        },
        "roots": [_relative_path(root, base) for root in roots],
        "settings": {
            "near_normal_dot": NEAR_NORMAL_DOT,
            "near_plane_tolerance": NEAR_PLANE_TOLERANCE,
            "exact_normal_dot": EXACT_NORMAL_DOT,
            "exact_plane_tolerance": EXACT_PLANE_TOLERANCE,
            "minimum_overlap": MINIMUM_OVERLAP,
            "full_coverage": FULL_COVERAGE,
        },
        "summary": _summary(models),
        "models": list(models),
    }


CSV_FIELDS = (
    "path",
    "file_sha256",
    "finding_id",
    "candidate_id",
    "repair_classification",
    "reason",
    "orientation",
    "overlap_class",
    "plane_quality",
    "element_a",
    "face_a",
    "element_b",
    "face_b",
    "overlap_area",
    "coverage_a",
    "coverage_b",
    "maximum_plane_error",
    "proposed_action",
)


def write_csv_report(path: Path, models: Sequence[dict[str, Any]]) -> None:
    validate_report_destinations((path,), ())
    stream = io.StringIO(newline="")
    writer = csv.DictWriter(stream, fieldnames=CSV_FIELDS, lineterminator="\n")
    writer.writeheader()
    for model in models:
        for finding in model["findings"]:
            writer.writerow(
                {
                    "path": model["path"],
                    "file_sha256": model["sha256"],
                    "finding_id": finding["finding_id"],
                    "candidate_id": finding["candidate_id"] or "",
                    "repair_classification": finding["repair_classification"],
                    "reason": finding["reason"],
                    "orientation": finding["orientation"],
                    "overlap_class": finding["overlap_class"],
                    "plane_quality": finding["plane_quality"],
                    "element_a": finding["a"]["element"],
                    "face_a": finding["a"]["face"],
                    "element_b": finding["b"]["element"],
                    "face_b": finding["b"]["face"],
                    "overlap_area": format(finding["overlap_area"], ".12g"),
                    "coverage_a": format(finding["coverage_a"], ".12g"),
                    "coverage_b": format(finding["coverage_b"], ".12g"),
                    "maximum_plane_error": format(finding["maximum_plane_error"], ".12g"),
                    "proposed_action": json.dumps(
                        finding["proposed_action"], sort_keys=True, separators=(",", ":")
                    )
                    if finding["proposed_action"]
                    else "",
                }
            )
    atomic_write_text(path, stream.getvalue())


def _coordinate_range_distance(value: Any) -> float:
    numeric = float(value)
    return max(0.0, -numeric, numeric - 16.0)


def _raw_closest_direction(vertices: Sequence[Vec3]) -> str:
    first_edge = _sub(vertices[1], vertices[0])
    second_edge = _sub(vertices[2], vertices[0])
    normal = _cross(first_edge, second_edge)
    if _dot(normal, normal) <= RAW_LOADER_EPSILON:
        return "up"
    # Direction.values() is DOWN, UP, NORTH, SOUTH, WEST, EAST. Java updates
    # only on a strictly greater dot product, so this order also preserves its
    # deterministic tie behaviour.
    directions: tuple[tuple[str, Vec3], ...] = (
        ("down", (0.0, -1.0, 0.0)),
        ("up", (0.0, 1.0, 0.0)),
        ("north", (0.0, 0.0, -1.0)),
        ("south", (0.0, 0.0, 1.0)),
        ("west", (-1.0, 0.0, 0.0)),
        ("east", (1.0, 0.0, 0.0)),
    )
    selected = "north"
    selected_dot = sys.float_info.min
    for name, direction in directions:
        candidate = _dot(normal, direction)
        if candidate > selected_dot:
            selected = name
            selected_dot = candidate
    return selected


def _raw_default_uv(vertices: Sequence[Vec3], nominal_face: str) -> tuple[float, ...]:
    values: list[float] = []
    for x, y, z in vertices:
        u, v = {
            "north": (16.0 - x, 16.0 - y),
            "south": (x, 16.0 - y),
            "west": (z, 16.0 - y),
            "east": (16.0 - z, 16.0 - y),
            "up": (x, z),
            "down": (x, 16.0 - z),
        }[nominal_face]
        values.extend((u, v))
    return tuple(values)


def _raw_effective_face_uv(
    face: dict[str, Any], vertices: Sequence[Vec3]
) -> tuple[float, ...]:
    if "uv" in face and isinstance(face["uv"], list) and len(face["uv"]) >= 4:
        uv = numeric_vector(face["uv"][:4], 4, "raw face uv")
        values: tuple[float, ...] = (
            uv[0], uv[3], uv[2], uv[3], uv[2], uv[1], uv[0], uv[1]
        )
    else:
        values = _raw_default_uv(vertices, _raw_closest_direction(vertices))
    offset_value = face.get("erydon_uv_offset")
    if offset_value is not None:
        offset = numeric_vector(offset_value, 2, "raw face erydon_uv_offset")
        values = tuple(
            value + offset[index % 2] for index, value in enumerate(values)
        )
    return values


def _raw_element_rotation_chains(
    document: dict[str, Any]
) -> tuple[list[Any], dict[int, tuple[RawRotation, ...]], dict[str, Any]]:
    elements = document.get("elements")
    if not isinstance(elements, list):
        raise ModelAuditError("Raw model elements must be an array")
    try:
        group_rotations, metadata = _raw_group_state(document, len(elements))
    except UnsupportedGeometry as error:
        raise ModelAuditError(f"Raw transform analysis failed: {error}") from error
    chains: dict[int, tuple[RawRotation, ...]] = {}
    for element_index, element in enumerate(elements):
        if not isinstance(element, dict):
            raise ModelAuditError(f"Raw element {element_index} is not an object")
        try:
            default_origin = _raw_vector3(
                element.get("origin"),
                "raw element origin",
                (8.0, 8.0, 8.0),
            )
            element_rotation = _parse_raw_rotation(
                element.get("rotation"), default_origin
            )
        except UnsupportedGeometry as error:
            raise ModelAuditError(
                f"Raw element {element_index} transform failed: {error}"
            ) from error
        chains[element_index] = (
            (() if element_rotation.identity else (element_rotation,))
            + group_rotations.get(element_index, ())
        )
    return elements, chains, metadata


def _raw_cull_boundary_state(
    document: dict[str, Any], *, honor_override: bool = True
) -> dict[str, bool]:
    """Match the raw loader's physical/effective cull-boundary predicate."""

    elements, rotation_chains, _ = _raw_element_rotation_chains(document)
    axes = {
        "down": (1, 0.0),
        "up": (1, 16.0),
        "north": (2, 0.0),
        "south": (2, 16.0),
        "west": (0, 0.0),
        "east": (0, 16.0),
    }
    state: dict[str, bool] = {}
    for element_index, element in enumerate(elements):
        faces = element.get("faces", {})
        if not isinstance(faces, dict):
            raise ModelAuditError(f"Raw element {element_index} faces is not an object")
        try:
            start = _raw_vector3(element.get("from"), "raw element from")
            end = _raw_vector3(element.get("to"), "raw element to")
        except UnsupportedGeometry as error:
            raise ModelAuditError(
                f"Raw element {element_index} cull-boundary analysis failed: {error}"
            ) from error
        for face_name in FACE_ORDER:
            face = faces.get(face_name)
            if not isinstance(face, dict):
                continue
            cullface = face.get("cullface")
            if cullface not in axes:
                continue
            override = face.get("erydon_cull_boundary_override", False)
            if not isinstance(override, bool):
                raise ModelAuditError(
                    "Raw erydon_cull_boundary_override must be boolean at "
                    f"element {element_index} face {face_name}"
                )
            try:
                vertices = tuple(
                    _transform_raw_vertex(vertex, rotation_chains[element_index])
                    for vertex in _raw_face_vertices(start, end, face_name, face)
                )
                vertices = _offset_raw_face_vertices(vertices, _raw_normal_offset(face))
            except UnsupportedGeometry as error:
                raise ModelAuditError(
                    f"Raw element {element_index} face {face_name} cull-boundary analysis failed: {error}"
                ) from error
            axis, expected = axes[cullface]
            physical_boundary = all(
                abs(vertex[axis] - expected) <= RAW_LOADER_EPSILON
                for vertex in vertices
            )
            state[f"/elements/{element_index}/faces/{face_name}"] = (
                physical_boundary or (honor_override and override)
            )
    return state


def _effective_uv_range_distances(
    document: dict[str, Any], *, raw_authoring: bool = False
) -> dict[str, float]:
    output: dict[str, float] = {}
    elements = document.get("elements")
    if not isinstance(elements, list):
        raise ModelAuditError("Model elements must be an array")
    raw_group_rotations: dict[int, tuple[RawRotation, ...]] = {}
    if raw_authoring:
        _, raw_group_rotations, _ = _raw_element_rotation_chains(document)
    for element_index, element in enumerate(elements):
        if not isinstance(element, dict):
            raise ModelAuditError(f"Element {element_index} is not an object")
        raw_rotations: tuple[RawRotation, ...] = ()
        if raw_authoring:
            raw_rotations = raw_group_rotations[element_index]
        faces = element.get("faces", {})
        if not isinstance(faces, dict):
            raise ModelAuditError(f"Element {element_index} faces is not an object")
        for face_name in FACE_ORDER:
            face = faces.get(face_name)
            if face is None:
                continue
            if not isinstance(face, dict):
                raise ModelAuditError(f"Element {element_index} face {face_name} is not an object")
            if not raw_authoring and face.get("texture", object()) is None:
                continue
            if raw_authoring:
                try:
                    start = _raw_vector3(element.get("from"), "raw element from")
                    end = _raw_vector3(element.get("to"), "raw element to")
                    vertices = tuple(
                        _transform_raw_vertex(vertex, raw_rotations)
                        for vertex in _raw_face_vertices(start, end, face_name, face)
                    )
                    values = _raw_effective_face_uv(face, vertices)
                except (UnsupportedGeometry, ModelAuditError) as error:
                    raise ModelAuditError(
                        f"Raw face {element_index}:{face_name} UV analysis failed: {error}"
                    ) from error
            else:
                uv = face["uv"] if "uv" in face else default_face_uv(element, face_name)
                values = numeric_vector(
                    uv, 4, f"elements[{element_index}].faces.{face_name}.uv"
                )
            output[f"/elements/{element_index}/faces/{face_name}"] = max(
                _coordinate_range_distance(value) for value in values
            )
    return output


RETIRED = (
    "Z-fighting repair plans and depth changes are retired. This audit is read-only. "
    "Review the reported face pair and fit or clip the shared surface."
)


def _retired_plan(*args: Any, **kwargs: Any) -> None:
    raise ModelAuditError(RETIRED)


# Fail closed for external scripts importing the former public entry points.
apply_nudge_plan = apply_full_recess_bulk_plan = _retired_plan
generate_bulk_nudge_plan = write_bulk_nudge_plan = validate_bulk_nudge_plan = _retired_plan


def run_self_test() -> None:
    face = {"texture": "#stone"}
    duplicate = {
        "elements": [
            {"from": [0, 0, 0], "to": [4, 4, 4], "faces": {"north": face}},
            {"from": [0, 0, 0], "to": [4, 4, 4], "faces": {"north": face}},
        ]
    }
    result = scan_model_document(
        duplicate,
        relative_path="self-test.json",
        source_sha256=hashlib.sha256(b"self-test").hexdigest(),
    )
    assert len(result["findings"]) == 1
    assert result["findings"][0]["repair_classification"] == "REPORT_ONLY"

    raw = {
        "elements": [
            {
                "from": [0, 0, 0],
                "to": [4, 4, 4],
                "rotation": {"x": 1, "y": 2, "z": 3, "origin": [8, 8, 8]},
                "faces": {"north": face},
            }
        ]
    }
    unsupported = scan_model_document(
        raw,
        relative_path="raw.json",
        source_sha256=hashlib.sha256(b"raw").hexdigest(),
        raw_authoring=True,
    )
    assert unsupported["status"] == "unsupported"
    assert unsupported["repair_eligible"] is False


def parse_args(argv: Sequence[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument(
        "roots",
        nargs="*",
        type=Path,
        help="model files or directories; defaults to ERYDON standard and raw block-model roots",
    )
    parser.add_argument("--base", type=Path, default=Path.cwd(), help="base path used in stable report IDs")
    parser.add_argument(
        "--json-report",
        type=Path,
        default=Path("build/reports/erydon-z-fighting.json"),
    )
    parser.add_argument(
        "--csv-report",
        type=Path,
        default=Path("build/reports/erydon-z-fighting.csv"),
    )
    def positive_integer(value: str) -> int:
        try:
            result = int(value)
        except ValueError as error:
            raise argparse.ArgumentTypeError("must be a positive integer") from error
        if result <= 0:
            raise argparse.ArgumentTypeError("must be a positive integer")
        return result

    parser.add_argument(
        "--max-files", type=positive_integer, help="scan only the first N stable-sorted files"
    )
    parser.add_argument("--self-test", action="store_true", help="run embedded safety checks and exit")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    for arg in argv:
        if arg.startswith(("--apply", "--bulk-apply", "--expect-plan", "--generate-bulk",
                           "--validate-bulk", "--include-full-recess", "--full-recess")):
            print(f"{arg.split('=', 1)[0]}: {RETIRED}", file=sys.stderr)
            return 2
    args = parse_args(argv)
    if args.self_test:
        run_self_test()
        print("model_z_fighting_safety self-test passed")
        return 0
    roots = args.roots or [
        Path("src/main/resources/assets/erydon/models/block"),
        Path("src/main/resources/assets/erydon/authoring_models/block"),
    ]
    try:
        paths = discover_model_files(roots, args.max_files)
        validate_report_destinations((args.json_report, args.csv_report), roots)
        models = [scan_model_file(path, base=args.base) for path in paths]
        report = build_report(models, roots, args.base)
        atomic_write_text(
            args.json_report, json.dumps(report, indent=2, sort_keys=True) + "\n"
        )
        write_csv_report(args.csv_report, models)
    except ModelAuditError as error:
        print(f"Z-fighting audit refused: {error}", file=sys.stderr)
        return 2
    summary = report["summary"]
    print(
        "Z-fighting report complete: "
        f"{summary['files']} files, {summary['findings']} findings, "
        "no source changes."
    )
    print(f"JSON: {args.json_report}")
    print(f"CSV:  {args.csv_report}")
    return 1 if summary["parse_or_read_errors"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
