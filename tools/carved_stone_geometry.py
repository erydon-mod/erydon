"""Geometry for the Romanesque and shell designs. One block is 16 units.
The +Z face looks out of the wall. All clipping happens before the game loads.
"""
from collections import defaultdict
from functools import lru_cache
from math import asin, ceil, cos, pi, radians, sin, sqrt
from pathlib import Path
import json

import shapely as sp
from shapely.geometry import Polygon, box
from generate_large_column_meshes import quadrangulate

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/erydon"
FRONT = (0, 0, 1)
BACK = (0, 0, -1)
UP = (0, 1, 0)


def cross(a, b, c):
    x, y, z = (b[i]-a[i] for i in range(3))
    u, v, w = (c[i]-a[i] for i in range(3))
    return y*w-z*v, z*u-x*w, x*v-y*u


def dot(a, b):
    return sum(x*y for x,y in zip(a,b))


def simplify(poly):
    points = list(dict.fromkeys(tuple(round(float(n), 6) for n in p) for p in poly))
    while len(points) > 2:
        for i,p in enumerate(points):
            n = cross(points[i-2], points[i-1], p)
            if dot(n,n) < 1.e-15:
                points.pop(i-1)
                break
        else:
            return points
    return []


def face(mesh, points, normal):
    p = simplify(points)
    if p:
        mesh.append(p if dot(cross(*p[:3]),normal) > 0 else p[::-1])


def triangles(shape):
    for poly in sp.get_parts(shape):
        if poly.area < 1.e-8:
            continue
        if not poly.interiors and len(poly.exterior.coords) <= 5 and poly.equals(poly.convex_hull):
            yield list(poly.exterior.coords)[:-1]
        else:
            yield from quadrangulate(poly)


def plane(mesh, shape, z, normal=FRONT):
    for p in triangles(shape):
        face(mesh, [(x,y,z) for x,y in p], normal)


def walls(mesh, shape, z0, z1, omit=None):
    for poly in sp.get_parts(sp.orient_polygons(shape)):
        if poly.geom_type != 'Polygon':
            continue
        for ring in (poly.exterior, *poly.interiors):
            coords = list(ring.coords)
            for (x,y),(u,v) in zip(coords, coords[1:]):
                if omit and omit(x,y,u,v):
                    continue
                face(mesh, [(x,y,z0),(u,v,z0),(u,v,z1),(x,y,z1)], (v-y,x-u,0))


def prism(mesh, shape, z0, z1):
    plane(mesh,shape,z1)
    plane(mesh,shape,z0,BACK)
    walls(mesh,shape,z0,z1)


def beam(mesh, start, end, profile, vertical=False):
    # A longitudinal sweep along X, or a jamb sweep along Y.
    src = []
    prism(src,Polygon(profile),start,end)
    if vertical:
        mesh.extend([[(a,c,b) for a,b,c in p[::-1]] for p in src])
    else:
        mesh.extend([[(c,a,b) for a,b,c in p] for p in src])


def join_depths(mesh):
    """Merge uninterrupted exposed returns of a relief across adjacent stone levels."""
    intervals = defaultdict(list)
    for p in mesh:
        if len(p)==4 and len(set(v[2] for v in p))==2 and len(set(v[:2] for v in p))==2:
            a,b=sorted(set(v[:2] for v in p))
            i,j=sorted(set(v[2] for v in p))
            normal=cross(*p[:3])
            if dot(normal,(b[1]-a[1],a[0]-b[0],0))<0:
                a,b=b,a
            intervals[a,b].append((i,j))
        else:
            yield p
    for (a,b),spans in intervals.items():
        merged=[]
        for low,high in sorted(spans):
            if merged and merged[-1][1]>=low:
                merged[-1]=(merged[-1][0],max(high,merged[-1][1]))
            else:
                merged.append((low,high))
        for lo,hi in merged:
            yield [(*a,lo),(*b,lo),(*b,hi),(*a,hi)]


def fit_planes(mesh):
    """Union coplanar panels and clip mating faces, including hidden assembly ends."""
    groups = defaultdict(lambda: ([],[]))
    result = []
    for poly in join_depths(mesh):
        p = simplify(poly)
        if not p:
            continue
        n = cross(*p[:3])
        for axis in range(3):
            if all(v[axis] == p[0][axis] for v in p):
                uv = Polygon([(v[(axis+1)%3],v[(axis+2)%3]) for v in p])
                if uv.area > 1.e-8:
                    groups[axis,p[0][axis]][int(n[axis]>0)].append(uv)
                break
        else:
            result.append(p)
    for (axis,d),sides in sorted(groups.items()):
        shapes = [sp.union_all(s) for s in sides]
        for i in (0,1):
            normal = [0,0,0]
            normal[axis] = 2*i-1
            surface = shapes[i].difference(shapes[1-i]).simplify(0)
            for t in triangles(surface):
                face(result, [tuple((d,u,v)[(k-axis)%3] for k in range(3)) for u,v in t], normal)
    return result


def clip(poly, distance):
    if not poly:
        return []
    out = []
    p = poly[-1]
    dp = distance(p)
    for q in poly:
        dq = distance(q)
        if dp*dq < 0:
            f = dp/(dp-dq)
            out.append(tuple(a+f*(b-a) for a,b in zip(p,q)))
        if dq >= 0:
            out.append(q)
        p,dp = q,dq
    return simplify(out)


def cell(mesh, x0, y0, low, high):
    result = []
    for p in mesh:
        # Assign a face exactly on a cut to the solid, not to its empty neighbour.
        n = cross(*p[:3])
        if any(all(v[k]==cut for v in p) and sign*n[k]>0 for k,cut,sign in
               ((0,x0,1),(0,x0+16,-1),(1,low,1),(1,high,-1))):
            continue
        for d in (lambda v:v[0]-x0, lambda v:x0+16-v[0], lambda v:v[1]-low, lambda v:high-v[1]):
            p = clip(p,d)
        if p:
            result.append([(x-x0,y-y0,z) for x,y,z in p])
    return result


def icon(mesh):
    pts = [v for p in mesh for v in p]
    bounds = [(min(t),max(t)) for t in zip(*pts)]
    scale = 15/max(b-a for a,b in bounds)
    return [[tuple(8+(u-(a+b)/2)*scale for u,(a,b) in zip(v,bounds)) for v in p] for p in mesh]


@lru_cache(maxsize=1)
def orders():
    """Extract the three actual rings of voussoirs and their centre stones.
    The front face of the left hand runtime component is its rotated south face.
    """
    root = ASSETS/'authoring_models/block/arch/romanesque'
    bands = defaultdict(list)
    for suffix,oy in [('corner_large_lower',32),('corner_large_upper',48),('top_large',48)]:
        doc = json.loads((root/f'arch_romanesque_{suffix}.json').read_text(encoding='utf8'))
        for element in doc['elements']:
            centre = suffix=='top_large'
            side = 'north' if centre else 'south'
            points = element['faces'][side]['erydon_vertices']
            depth = points[0][2] if centre else 16-points[0][2]
            ring = {-0.5:0, 1.5:1, 2.75:2, 2.751:2}.get(round(depth,6))
            if ring is None:
                continue
            for mirror in ([False] if centre else [False,True]):
                pts = []
                for x,y,_ in points:
                    x = 16+x if centre else 16-x
                    pts.append((48-x if mirror else x,y+oy))
                bands[ring].append(Polygon(pts))
    return [sp.union_all(bands[j]) for j in range(3)]


def opening(radius, low):
    # Same 22.5 degree joints and flat keystone as the original three-block arch.
    rim = [(24+radius*cos(a)/cos(pi/16),40+radius*sin(a)/cos(pi/16))
           for a in [(j+.5)*pi/8 for j in range(8)]]
    return [(24+radius,low),*rim,(24-radius,low)]


@lru_cache(maxsize=2)
def arch(low):
    # Cut the backing to meet each faceted course. The opening below the spring
    # continues as the three jambs. The stamp is cropped at the lower impost.
    mesh = []
    prev = Polygon()
    bounds = box(0,low,48,64)
    levels = ((-.5,0.,1.5),(1.5,1.875,2.75),(2.75,3.125,8.))
    for j,(near,seat,far) in enumerate(levels):
        r = (20.17948,16.14634,12.91983)[j]
        contour = opening(r,low)
        frame = bounds.difference(Polygon(contour))
        # Extend the original jamb course down to the sill.
        courses = []
        start = (28.590,28.410,28.07747)[j]
        left = (0,4.25187,8.17587)[j]
        pitch = (start-low)/(3 if low==4 else 1)
        for i in range(3 if low==4 else 1):
            a = low+i*pitch
            b = low+(i+1)*pitch-.25
            courses.extend([box(left,a,24-r,b),box(24+r,a,48-left,b)])
        stones = sp.union_all([*courses,orders()[j]]).intersection(frame).difference(prev)
        plane(mesh,stones,8-near)
        walls(mesh,stones,8-seat,8-near)
        plane(mesh,frame.difference(prev.union(stones)),8-seat)
        walls(mesh,frame,8-far,8-seat)
        prev = frame
    return fit_planes(mesh),contour


def stamps(mesh,x,X,y,Y,z,Z,n):
    master, aperture = arch(24)
    step = (X-x)/n
    for i in range(n):
        for p in master:
            if i and all(u==0 for u,_,_ in p) or i<n-1 and all(u==48 for u,_,_ in p):
                continue
            mesh.append([(x+(i+u/48)*step,y+(v-24)*(Y-y)/40,z+d*(Z-z)/8.5) for u,v,d in p])
    # The back of each little recess is flush with the moulding's core.
    for i in range(n):
        plane(mesh,Polygon([(x+(i+u/48)*step,y+(v-24)*(Y-y)/40) for u,v in aperture]),z)


def round_recess(mesh, boundary, spring, depth):
    """Barrel wall rolling into the faceted half dome, meeting the innermost arch."""
    contour = []
    for a,b in zip(boundary,boundary[1:]):
        contour.append(a)
        if min(a[1],b[1]) < spring < max(a[1],b[1]):
            k=(spring-a[1])/(b[1]-a[1])
            contour.append(tuple(v+k*(w-v) for v,w in zip(a,b)))
    contour.append(boundary[-1])

    def hood(p,j):
        x,y,z = p
        a = j*pi/30
        return x*cos(a),min(y,spring)+max(0,y-spring)*cos(a),z-depth*sin(a)

    for a,b in zip(contour,contour[1:]):
        for j in range(15):
            poly = [hood(a,j),hood(b,j),hood(b,j+1),hood(a,j+1)]
            x,y,z = poly[0]
            face(mesh,poly,(-x,min(0,spring-y),a[2]-z))


def romanesque():
    mesh = []
    master,contour = arch(4)
    throat = 16-16/3
    def point(x,y,z):
        return (x-24)*2/3, 8+(y-4)*2/3, throat+z*2/3
    for poly in master:
        mesh.append([point(*p) for p in poly])
    boundary = [point(x,y,0) for x,y in contour]
    round_recess(mesh,boundary,32,9.1)
    # Back and side returns surround the domed inner face.
    plane(mesh,box(-16,8,16,48),0,BACK)
    for x in (-16,16):
        face(mesh,[(x,8,0),(x,48,0),(x,48,throat),(x,8,throat)],(x,0,0))
    face(mesh,[(-16,48,0),(16,48,0),(16,48,throat),(-16,48,throat)],UP)
    floor = [(-16,0),(16,0),(16,throat)]
    floor.extend([(boundary[0][0]*cos(j*pi/30),throat-9.1*sin(j*pi/30)) for j in range(31)])
    floor.append((-16,throat))
    for t in triangles(Polygon(floor)):
        face(mesh,[(x,8,z) for x,z in t],(0,-1,0))
    prism(mesh,box(-16,0,16,8),0,16)
    for x in (-8,8):
        beam(mesh,x-1.25,x+1.25,[(4,16),(4,16.7),(6.4,18.5),(6.4,16)])
    beam(mesh,-12,12,[(8,19),(7.15,19),(6.95,18.5),(6.4,18.5),(6.4,16),(8,16)])
    return fit_planes(mesh), 32, 0


@lru_cache(maxsize=1)
def jamb_motif():
    # Read the published shaft's actual 86 south-facing stone ornaments.
    import model_z_fighting_safety as geometry
    source = ASSETS/'models/block/surround/guilloche/surround_guilloche_shaft.json'
    elements = json.loads(source.read_text(encoding='utf-8-sig'))['elements']
    faces,issues = geometry._build_faces(elements)
    if issues:
        raise ValueError(issues)
    panels = [f.vertices for f in faces if f.element_index>=7 and f.face_name=='south']
    assert len(panels)==86
    return panels


def guilloche(mesh, x, y, height):
    layers = defaultdict(list)
    field = box(x-2,y,x+2,y+height)
    for i in range(ceil(height/16)):
        for panel in jamb_motif():
            p = Polygon([(x+u-8,y+v+16*i) for u,v,d in panel]).intersection(field)
            if p.area>1.e-8:
                layers[round(panel[0][2]-5,6)].append(p)
    previous = Polygon()
    levels = sorted(layers,reverse=True)+[0]
    for z,Z in zip(levels,levels[1:]):
        if z<=0:
            raise ValueError('Invalid guilloche depth')
        shape = sp.union_all([previous,*layers[z]])
        plane(mesh,shape-previous,z)
        walls(mesh,shape,Z,z)
        previous = shape
    plane(mesh,field-previous,0)
    walls(mesh,field,-16,0)
    plane(mesh,field,-16,BACK)


def byzantine():
    mesh = []
    top,r,sill,shoulder = 48,16,5,1.5
    spring = top-r-2.35
    beam(mesh,-24,24,[(0,-16),(0,1),(1.5,1),(2.5,2),(2.5,3),(3.3,3),(3.3,3.7),
                       (4.65,3.7),(5,3.32),(5,-16)])
    for x in [-20,20]:
        guilloche(mesh,x,sill,spring-sill)
        for sign in [-1,1]:
            profile=[(x+sign*v,z) for v,z in [(2,-16),(4,-16),(4,.38),(3.46,.38),
                     (3.15,.86),(2.72,.86),(2.37,.5),(2,.5)]]
            beam(mesh,sill,spring,profile,True)
        stop=sqrt(r*r-shoulder*shoulder)
        a,b=(-24,-stop) if x<0 else (stop,24)
        # Spring stones finish at the shell, with a clean joint to both uprights.
        beam(mesh,a,b,[(spring,0),(spring,1.5),(spring+.86,1.5),
                       (spring+shoulder,.99),(spring+shoulder,0)])
        prism(mesh,box(x-4,spring,x+4,spring+shoulder),-16,0)
    N,M=66,12
    theta0=asin(shoulder/r)
    angles=[0]+[theta0+(pi-2*theta0)*i/N for i in range(N+1)]+[pi]

    def dome(i,j):
        theta=angles[i]
        t=pi*j/(2*M)
        d=-14.8*cos(t)-1.72*sin(theta*11)**2*sin(2*t)
        return r*cos(theta)*sin(t),spring+r*sin(theta)*sin(t),d

    # Eleven full shell flutes. Split the non-planar patches along their own diagonals.
    for i in range(N+2):
        for j in range(M):
            a,b,c,d = dome(i,j),dome(i,j+1),dome(i+1,j+1),dome(i+1,j)
            face(mesh,[a,b,c],FRONT)
            face(mesh,[a,c,d],FRONT)
    floor = []
    for side in (1,-1):
        for j in range(M):
            a,b = dome(0,j+1),dome(0,j)
            u = (side*a[0],spring,a[2])
            v = (side*b[0],spring,b[2])
            face(mesh,[(u[0],sill,u[2]),(v[0],sill,v[2]),v,u],FRONT)
        for j in (range(M,-1,-1) if side>0 else range(1,M+1)):
            p = dome(0,j)
            floor.append((side*p[0],p[2]))
    for t in triangles(Polygon([(-16,-16),(16,-16),*floor])):
        face(mesh,[(x,sill,z) for x,z in t],(0,-1,0))
    profile=[(0,0),(0,.75),(.34,1.28),(.9,1.28),(1.45,.5),(1.8,.5),(1.8,.84),(2.35,.84),(2.35,0)]
    def course(offset,z):
        radius=r+offset
        cut=asin(shoulder/radius)
        return [(radius*cos(cut+(pi-2*cut)*i/N),spring+radius*sin(cut+(pi-2*cut)*i/N),z)
                for i in range(N+1)]
    rings=[course(*p) for p in profile]
    for a,b in zip(rings,rings[1:]):
        for i in range(N):
            mesh.append([a[i],b[i],b[i+1],a[i+1]])
    # At the spring the moulding and the impost meet on a single plane.
    for i in (0,-1):
        for t in triangles(Polygon([(p[i][0],p[i][2]) for p in rings])):
            face(mesh,[(x,spring+shoulder,z) for x,z in t],(0,-1,0))
    y = spring+shoulder
    rim = [(x,h) for x,h,_ in rings[-1]]
    for half in ([(-24,y),(-24,top),*rim[N//2:]],[(24,top),(24,y),*rim[:N//2+1]]):
        plane(mesh,Polygon(half),0)
    plane(mesh,box(-24,y,24,top),-16,BACK)
    plane(mesh,box(-16,sill,16,y),-16,BACK)
    face(mesh,[(-24,top,-16),(24,top,-16),(24,top,0),(-24,top,0)],UP)
    for x in [-24,24]:
        face(mesh,[(x,y,-16),(x,top,-16),(x,top,0),(x,y,0)],(x,0,0))
    return fit_planes([[(x,h,z+16) for x,h,z in p] for p in mesh]),48,2.35


def alcoves(kind):
    # The Byzantine spring is 2.35 units below the final course. Shift the ownership
    # cut to the spring, so each additional middle row adds one unscaled repeat.
    mesh,width,drop = kind()
    parts = {}
    for n,spans in [(1,['single']),(2,['left','right']),(3,['triple_left','triple_center','triple_right'])]:
        run = [[(n*8+x*n*16/width, y,z) for x,y,z in p] for p in mesh]
        if n*16==width:
            parts['icon'] = icon(run)
        short = [[(x,y/3,z) for x,y,z in p] for p in run]
        for j,span in enumerate(spans):
            parts['single_'+span] = cell(short,16*j,0,0,16)
            parts['base_'+span] = cell(run,16*j,0,0,16-drop)
            parts['middle_'+span] = cell(run,16*j,16,16-drop,32-drop)
            parts['top_'+span] = cell(run,16*j,32,32-drop,48)
    return parts


def band(mesh,x,X,y,Y,depth,front,n):
    # Hollow the projection to the exact outlines of the stone rings. A single
    # rear plane closes the assembly behind both the recesses and the rings.
    outline=box(x,y,X,Y)
    plane(mesh,outline,0,BACK)
    walls(mesh,outline,0,depth)
    stamps(mesh,x,X,y,Y,depth,front,n)


def cornices():
    m=[]
    beam(m,0,16,[(8,0),(8,1.5),(8.3,1.5),(8.6,2.1),(9,2.1),(9,0)])
    band(m,0,16,9,13.5,1,2.15,3)
    beam(m,0,16,[(13.5,0),(13.5,2.3),(13.95,2.3),(13.95,2.7),(14.72,3.48),
                 (15.15,3.48),(15.15,4.25),(16,4.25),(16,0)])
    straight=fit_planes(m)
    # A NORTH inner corner returns to WEST. Give each arm its own half of the mitre.
    inner=[]
    for p in straight:
        a=clip(p,lambda v:v[0]-v[2])
        if a:
            inner.extend((a,[(z,y,x)for x,y,z in a[::-1]]))
    # The external return is solid. Every adjacent arch remains complete and
    # the top and bottom sweeps meet at the same 45 degree mitre.
    outer = []
    profile = [(8,0),(8,1.5),(8.3,1.5),(8.6,2.1),(9,2.1),(9,1.8),(10.51,1.8),
               (10.51,2.17),(10.96,2.17),(10.96,1.8),(13.5,1.8),(13.5,2.3),
               (13.95,2.3),(13.95,2.7),(14.72,3.48),(15.15,3.48),(15.15,4.25),
               (16,4.25),(16,0)]
    for (h,d),(H,D) in zip(profile,profile[1:]):
        face(outer,[(0,h,d),(d,h,d),(D,H,D),(0,H,D)],(0,d-D,H-h))
    for t in triangles(Polygon(profile)):
        face(outer,[(0,h,d) for h,d in t],(-1,0,0))
    outer.extend([[(z,y,x) for x,y,z in p[::-1]] for p in list(outer)])
    return {'straight':straight, 'inner':fit_planes(inner), 'outer':fit_planes(outer), 'icon':icon(straight)}


def lintel(mesh,x,X,bottom,count,cap=0):
    y=bottom
    a,b=x-max(0,-cap)*1.7,X+max(0,cap)*1.7
    beam(mesh,x,X,[(y,0),(y,6.2),(y+.69,6.2),(y+.69,0)])
    band(mesh,x,X,y+.69,y+4.6,4.86,6.25,count)
    beam(mesh,(a+x)/2,(b+X)/2,[(y+4.6,0),(y+4.6,6.3),(y+5.4,6.3),
                              (y+6.32,7.6),(y+7.03,7.6),(y+7.03,0)])
    beam(mesh,a,b,[(y+7.03,0),(y+7.03,9),(y+8.42,9),(y+8.42,0)])


def jamb(m,x,low,high,base,capital):
    # The two engaged shafts occupy only the front half of their circles.
    # Close the exposed part of the backing around their actual outlines.
    def row(a,b,half,depth):
        prism(m,box(x-half,a,x+half,b),0,depth)
    scale=min(1,(high-low)/12)
    bot=low+3.65*scale if base else low
    top=high-4*scale if capital else high
    if base:
        row(low,low+2.9*scale,4.7,6)
        row(low+2.9*scale,bot,4.9,6.4)
    if capital:
        row(top,high-2.85*scale,4.3,5.65)
        row(high-2.85*scale,high-1.6*scale,4.7,6.2)
        row(high-1.6*scale,high,5,6.95)
    if base:
        curve=[(1.89,bot),(1.89,bot+.9*scale),(1.56,bot+1.33*scale)]
    else:
        curve=[(1.56,bot)]
    if capital:
        curve.extend([(1.56,top-1.45*scale),(1.8,top-1.45*scale),(1.8,top-scale),(2,top)])
    else:
        curve.append((1.56,top))
    # A short jamb compresses both collars into the available shaft course.
    if base and capital and curve[-3][1]<curve[2][1]:
        curve=[(1.89,bot),(1.56,bot+.2),(1.56,top-.2),(2,top)]
    row(bot,top,4,3)
    for cx in (x-2,x+2):
        def point(r,h,i):
            return cx+r*cos(i*pi/6),h,3+r*sin(i*pi/6)
        for (r,h),(R,H) in zip(curve,curve[1:]):
            for i in range(6):
                a,b,c,d=point(r,h,i),point(R,H,i),point(R,H,i+1),point(r,h,i+1)
                face(m,[a,b,c,d],((H-h)*cos((i+.5)*pi/6),r-R,(H-h)*sin((i+.5)*pi/6)))
        for sign,(r,y) in [(-1,curve[0]),(1,curve[-1])]:
            for i in range(6):
                face(m,[(cx,y,3),point(r,y,i),point(r,y,i+1)],(0,sign,0))
        plane(m,Polygon([(cx+r,h)for r,h in curve]+[(cx-r,h)for r,h in curve[::-1]]),3,BACK)


def hearth(m,x,X,back=0):
    beam(m,x,X,[(0,back),(0,9),(1,9),(1.5,10),(2.4,10),(2.4,back)])


def surrounds():
    parts={}
    step=16/3
    for s,cx in [('',8),('_lh',10.666667),('_rh',5.333333)]:
        for part in ('corbel','shaft','plinth','short_jamb'):
            base=part in ('plinth','short_jamb')
            cap=part in ('corbel','short_jamb')
            m=[]
            jamb(m,cx,0,7.58 if cap else 16,base,cap)
            if cap:
                if s:
                    lintel(m,step,2*step,7.58,1,-1 if s=='_lh' else 1)
                else:
                    lintel(m,8-step,8+step,7.58,2)
            parts[part+s]=fit_planes(m)
    for prefix in ('','short_'):
        for s,x,X,n in [('',0,16,3),('_stub_lh',0,step,1),('_stub_rh',2*step,16,1)]:
            m=[]
            lintel(m,x,X,7.58,n)
            parts[prefix+'mantel'+s]=fit_planes(m)
    m=[]
    hearth(m,0,16)
    parts['hearth']=fit_planes(m)
    # Fit the hearth to the front and ends of the plinth. When a bottom row
    # is absent, both stubs disappear and leave the door opening unobstructed.
    m=[]
    l,r=10.666667-4.7,10.666667+4.7
    hearth(m,4.2,l)
    hearth(m,l,r,6)
    hearth(m,r,16)
    left=fit_planes(m)
    parts['hearth_stub_lh']=left
    parts['hearth_stub_rh']=[[(16-x,y,z)for x,y,z in p[::-1]]for p in left]
    assembly=[]
    for col,base,top in [(0,['plinth_lh','hearth_stub_lh'],['corbel_lh','mantel_stub_rh']),
                         (1,['hearth'],['mantel']),(2,['plinth_rh','hearth_stub_rh'],['corbel_rh','mantel_stub_lh'])]:
        for row,names in enumerate([base,top]):
            for name in names:
                assembly.extend([[(16*col+x,16*row+y,z)for x,y,z in p]for p in parts[name]])
    parts['icon']=icon(fit_planes(assembly))
    return parts
