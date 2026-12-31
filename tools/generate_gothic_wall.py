"""Build ERYDON's common Gothic wall meshes. Blender 5.2, factory startup, no scene.
blender -b --factory-startup --python-exit-code 1 --python tools/generate_gothic_wall.py
The stone is drawn from profiles. Keep each reveal and both rolled lips of the lights.
One open boundary is shared by successive arms, even where it bisects a little rose.
"""
from pathlib import Path
from math import cos, sin, radians, pi, atan2, sqrt
import bpy, bmesh, math, json
from mathutils import Vector
from mathutils.geometry import tessellate_polygon

stone=bpy.data.materials.new('Stone')
class Drawing:
    def __init__(self):
        self.v=[]; self.index={}; self.f=[]; self.facekeys=set();self.turn=0;self.loc=(0,0);self.mitre=(0,0);self.bounds=(0,0);self.rounded=set();self.roots=set();self.tangents={}
    def ix(self,p):
        a,b,z=p
        x,y=((a,b),(-b,a),(-a,-b),(b,-a))[self.turn%4]
        key=(round(self.loc[0]+x,7),round(self.loc[1]+y,7),round(z,7))
        if key not in self.index:self.index[key]=len(self.v);self.v.append(key)
        return self.index[key]
    def polygon(self,p):
        idx=list(dict.fromkeys(self.ix(q) for q in p))
        if len(idx)<3:return
        if len(idx)==3:
            a,b,c=[Vector(self.v[t]) for t in idx]
            if (b-a).cross(c-a).length<.000000001:return
        key=tuple(sorted(idx))
        if key in self.facekeys:raise ValueError(('double',p))
        self.facekeys.add(key);self.f.append(idx)
    def mesh(self,name):
        m=bpy.data.meshes.new(name);m.from_pydata(self.v,[],self.f);m.update()
        b=bmesh.new();b.from_mesh(m)
        bmesh.ops.recalc_face_normals(b,faces=list(b.faces))
        # The rail meets the pier along open boundaries. Use the rolled
        # edges to pick the outside of each connected component consistently.
        if self.tangents:
            b.normal_update()
            visited=set()
            for start in b.faces:
                if start in visited or not all(v.index in self.tangents for v in start.verts):continue
                pending=[start];island=[];score=0
                while pending:
                    f=pending.pop()
                    if f in visited:continue
                    visited.add(f);island.append(f)
                    if all(v.index in self.tangents for v in f.verts):
                        score+=sum(f.normal.dot(self.tangents[v.index]) for v in f.verts)
                    for ed in f.edges:
                        if ed.is_manifold:
                            pending.extend(neighbour for neighbour in ed.link_faces if neighbour not in visited)
                if score<0:bmesh.ops.reverse_faces(b,faces=island)
            b.normal_update()
        # On an attached side the two returns under the coping are open islands.
        b.normal_update()
        for f in b.faces:
            if min(v.co.z for v in f.verts) >= .89999 and max(v.co.z for v in f.verts) <= 1.00001:
                for i in (0,1):
                    if all(abs(abs(v.co[i])-.18)<.00001 for v in f.verts) and f.normal[i]*f.verts[0].co[i]<0:
                        f.normal_flip()
        # Continuous mouldings have shared normals. The arrises remain crisp.
        for f in b.faces:f.smooth=True
        for edge in b.edges:
            edge.smooth=(edge.is_manifold and edge.calc_length()<.50 and edge.calc_face_angle(0)<radians(41))
            if edge.is_manifold and all(v.index in self.rounded for v in edge.verts):
                # Blend across the fillet and the pierced edge. Stop at the planar stone field.
                edge.smooth=not all(v.index in self.roots for v in edge.verts)
        b.to_mesh(m);b.free();m.update();m.materials.append(stone);m.calc_loop_triangles()
        # Use the analytical tangent at each station on the rounded moulding.
        # The planar web and ribs keep the normals from their own faces.
        if self.tangents:
            normals=[(0.,0.,0.)]*len(m.loops)
            for polygon in m.polygons:
                if all(t in self.rounded for t in polygon.vertices) and any(t not in self.roots for t in polygon.vertices):
                    for loop in polygon.loop_indices:
                        idx=m.loops[loop].vertex_index
                        if idx in self.tangents:
                            vec=self.tangents[idx]
                            normals[loop]=vec
            m.normals_split_custom_set(normals)
            m.update()
        return m
def face(*args):d.polygon(args)
def strip(a,b,closed=False):
    assert len(a)==len(b)
    for i in range(0 if closed else 1,len(a)):face(a[i-1],a[i],b[i],b[i-1])
def xz(poly,y):return [(x,y,z) for x,z in poly]
def area(p):return sum(p[i-1][0]*p[i][1]-p[i-1][1]*p[i][0] for i in range(len(p)))*.5
def wallface(poly,y,holes=()):
    if not holes:
        d.polygon(xz(poly,y));return
    loops=[poly if area(poly)>0 else poly[::-1]]+[a if area(a)<0 else a[::-1] for a in holes]
    vv=sum(loops,[]);tris=tessellate_polygon([[Vector(q) for q in loop] for loop in loops])
    expected=abs(area(poly))-sum(abs(area(h)) for h in holes)
    actual=sum(abs(area([vv[i] for i in t])) for t in tris)
    if abs(expected-actual)>0.000002:raise ValueError(("contour",expected,actual,poly,holes))
    for t in tris:d.polygon(xz([vv[i] for i in t],y))
def circle(cx,z,r,n=10):return [(cx+r*cos(2*pi*i/n),z+r*sin(2*pi*i/n)) for i in range(n)]
def foil(cx,z,r,n=6):
    # Four circular lobes with true cusps, sampled only along the curves.
    p=[];h=.572;R=1-h
    angle=pi/4+math.asin(h/(R*sqrt(2)))
    for i in range(4):
        a=i*pi/2
        for j in range(n):
            ang=a+angle*([-1,-.722,-.386,0,.386,.722][j] if n==6 else [-1,-.50,0,.50][j])
            p.append((cx+r*(h*cos(a)+R*cos(ang)),z+r*(h*sin(a)+R*sin(ang))))
    return p
def clover(cx,z,r,n):
    # A tangent fillet joins adjacent circular lobes at each cusp.
    offset=.535 if n==7 else .618;bulb=1-offset;fillet=.065 if n==7 else .084
    t=.5*(offset+sqrt(2*(bulb+fillet)**2-offset**2))
    start=atan2(t,t-offset)
    arc=[(t-fillet/sqrt(2),-t+fillet/sqrt(2))]
    for j in range(n-1):
        a=start*(2*j/(n-2)-1)
        arc.append((offset+bulb*cos(a),bulb*sin(a)))
    return [(cx+r*(x*cos(a)-y*sin(a)),z+r*(x*sin(a)+y*cos(a))) for a in (0,pi/2,pi,1.5*pi) for x,y in arc]
def bridge(a,b):
    # Keep each face of the moulding facing out. The tangent can turn past a
    # radial line at the root of a lobe, so marry the two courses by area.
    N,M=len(a)//4,len(b)//4
    table={(0,0):(0,[])}
    for i in range(N+1):
        for j in range(M+1):
            if (i,j) not in table:continue
            cost,path=table[i,j]
            for di,dj in ((1,0),(0,1)):
                u,v=i+di,j+dj
                if u>N or v>M:continue
                P=[a[i],a[u],b[j]] if di else [a[i],b[v],b[j]]
                ar=area([(x,z) for x,y,z in P])
                if ar<=1e-9:continue
                e=sum((p[0]-q[0])**2+(p[2]-q[2])**2 for p,q in zip(P,P[1:]+P[:1]))
                score=cost+(e/ar)**1.4
                if (u,v) not in table or score<table[u,v][0]:table[u,v]=(score,path+[(i,j,u,v)])
    for k in range(4):
        for i,j,u,v in table[N,M][1]:
            d.polygon([a[(k*N+i)%(N*4)],a[(k*N+u)%(N*4)],b[(k*M+v)%(M*4)],b[(k*M+j)%(M*4)]])
def scale(p,cx,z,sx,sz):return [(cx+(x-cx)*sx,z+(h-z)*sz) for x,h in p]
def square(z,r):return [(-r,-r,z),(r,-r,z),(r,r,z),(-r,r,z)]
def crown(rings,low=False,high=False):
    for a,b in zip(rings,rings[1:]):strip(a,b,True)
    if low:d.polygon(rings[0])
    if high:d.polygon(rings[-1])
def sqcourse(profile,**kw):crown([square(z,r) for z,r in profile],**kw)
def roundcourse(x,y,profile,n=8,star=0,**kw):
    crown([[(x+r*cos(2*pi*j/n)*(1-star*(j%2)),y+r*sin(2*pi*j/n)*(1-star*(j%2)),z) for j in range(n)] for z,r in profile],**kw)
# The attachment is the actual flank of the stepped pedestal. Shared rail ends
# have no caps, and attached pier sides omit the covered strip on every course.
plinth=[(0,.232,.092),(.139,.232,.092),(.162,.207,.073),(.332,.201,.088),(.353,.18,.088),(.371,.18,.064)]
cap=[(.900,.18,.058),(.912,.18,.074),(.923,.18,.074),(.948,.18,.057),(.953,.18,.088),(.969,.18,.088),(1.,.18,.046)]
def flank(path,join):
    for (z1,r1,h1),(z2,r2,h2) in zip(path,path[1:]):
        if join:
            for sgn in (-1,1):face((sgn*r1,-r1,z1),(sgn*h1,-r1,z1),(sgn*h2,-r2,z2),(sgn*r2,-r2,z2))
        else:face((-r1,-r1,z1),(r1,-r1,z1),(r2,-r2,z2),(-r2,-r2,z2))
def niche():
    basic=[(-.112,.393),(-.112,.788),(-.095,.875),(-.054,.946),(0,1.006)]
    basic+= [(-x,z) for x,z in basic[-2::-1]]
    jamb=[(-.18,.371),(.18,.371),(.18,1.035),(-.18,1.035)]
    wallface(jamb,-.18,[basic])
    ornament=[xz(scale(basic,0,.69,sx,sz),-v) for sx,sz,v in ((1,1,.18),(.884,.964,.195),(.736,.923,.141),(.592,.873,.166),(.51,.82,.115))]
    crown(ornament,high=True)
def gothic_gable():
    # A four-way pierced lantern with a V-shaped spring line. Its mitred slopes
    # meet the central pyramid along the exact intersections of both roof planes.
    h0=1.148; peak=1.462; radius=.165;k=1.26;h=peak-k*radius
    hood=[(-radius,h),(0,peak),(radius,h)]
    under=[(-radius,h-.048),(0,peak-.048),(radius,h-.048)]
    hole=foil(0,1.264,.084,4)
    wallface([(-radius,h0),(radius,h0)]+under[::-1],-radius,[hole])
    carving=[xz(hole,-radius),xz(scale(hole,0,1.264,.83,.83),-.188),xz(scale(hole,0,1.264,.83,.83),-.111)]
    strip(carving[0],carving[1],True)
    carving[2]=carving[2][::2]
    for j in range(8):
        u,v=carving[2][j-1],carving[2][j]
        a,b,c=[carving[1][2*j-i] for i in (2,1,0)]
        face(a,b,u);face(b,v,u);face(b,c,v)
    d.rounded.update(d.ix(p) for loop in carving for p in loop)
    d.roots.update(d.ix(p) for loop in (carving[0],carving[-1]) for p in loop)
    # Inner faces of the hollow lantern.
    inner=[(-.111,h0),(.111,h0),(.111,1.338),(0,1.409),(-.111,1.338)]
    wallface(inner,-.111,[scale(hole[::2],0,1.264,.83,.83)])
    face((-.111,-.111,1.338),(0,-.111,1.409),(.111,-.111,1.338),(0,0,1.409))
    mid=[(-radius,h-.027),(0,peak-.027),(radius,h-.027)]
    rim=[(-radius,h-.011),(0,peak-.011),(radius,h-.011)]
    strip(xz(under,-radius),xz(mid,-.203)); strip(xz(mid,-.203),xz(rim,-.203));strip(xz(rim,-.203),xz(hood,-radius))
    for u in (-radius,radius):face((u,-radius,h-.048),(u,-.203,h-.027),(u,-.203,h-.011),(u,-radius,h))
    a=1.75;g=4.;valley=(a-peak)/(g-k);top=(a-peak)/g
    for sgn in [-1,1]:
        face((0,-radius,peak),(sgn*radius,-radius,h),
             (sgn*.159,-.159,peak-.159*k),(sgn*.117,-.159,peak-.117*k),
             (sgn*.117,-.117,peak-.117*k),(sgn*valley,-valley,peak-k*valley),(0,-top,peak))
    face((-valley,-valley,peak-k*valley),(0,-top,peak),(valley,-valley,peak-k*valley),(.031,-.031,1.626),(-.031,-.031,1.626))
    # The corner turret starts on a square opening shared by both roof pitches.
    base=[(u,-v,peak-k*min(u,v)) for u,v in ((.117,.159),(.159,.159),(.159,.117),(.117,.117))]
    crown([base]+[[(x+.138,y-.138,h) for x,y,h in square(z,r)] for z,r in [
        (1.367,.021),(1.386,.032),(1.41,.018),(1.452,0)]])
def pier(x,joins=(1,3),y=0,plain=False):
    d.loc=(x,y)
    d.polygon(square(0,.232))
    for side in range(4):
        d.turn=side
        linked=side in joins
        flank(plinth[:-1] if linked else plinth,linked)
        if linked:
            # Cut the entire rail outline in the pier face. Everything between
            # B and M moves as one profile with the grade. Both outside
            # corners stay on the pier, leaving two simple ruled shoulders.
            for sg in (-1,1):
                def at(t,h):return (sg*t,-.18,h)
                a,b=at(.18,.353),at(.088,.353)
                border=[b,at(.064,.371),at(.032,.371),at(.022,.628),at(.022,.9)]
                rim=[at(t,h) for h,r,t in cap]
                k,l,m=rim[-3:]
                n=at(.18,1.035)
                d.polygon(border+rim[:-2])
                face(a,b,k)
                face(a,k,n)
                face(k,l,n)
                face(l,m,n)
            face((-.18,-.18,1.035),(-.046,-.18,1.),(.046,-.18,1.),(.18,-.18,1.035))
        elif plain:flank([(.371,.18,0),(1.035,.18,0)],False)
        else:niche()
    d.turn=0
    if plain:
        # The unadorned end of a rail when the player turns piers off.
        d.polygon(square(1.035,.18))
        return
    sqcourse([(1.035,.18),(1.054,.205),(1.069,.174),(1.092,.218),(1.121,.218),(1.138,.181),(1.148,.165)],high=True)
    for side in range(4):d.turn=side;gothic_gable()
    d.turn=0
    sqcourse([(1.626,.031),(1.651,.047),(1.666,.031)],high=True)
    # Finial stem, four curled leaves and diamond tip.
    roundcourse(0,0,[(1.666,.033),(1.701,.025),(1.735,.041),(1.763,.025),(1.791,.046),(1.849,0)],4,.21,high=True)
    for side in range(4):
        d.turn=side
        path=[(.018,1.680,.013),(.052,1.723,.024),(.080,1.717,.014),(.088,1.687,0)]
        sprig=[]
        for i,(v,z,r) in enumerate(path):
            u1,zz1,_=path[max(0,i-1)];u2,zz2,_=path[min(len(path)-1,i+1)]
            a=atan2(zz2-zz1,u2-u1)
            sprig.append([(r*cos(j*2*pi/3),-v+r*sin(j*2*pi/3)*sin(a),z+r*sin(j*2*pi/3)*cos(a)) for j in range(3)])
        crown(sprig)
    d.turn=0;d.loc=(0,0)
def moulding(a,b,table,left,right,foot):
    def edge(z,r,t):
        return (a+r if left else a,b-r if right else b,t,z)
    layers=[edge(*t) for t in table]
    for (x,y,t,z),(x1,y1,t1,z1) in zip(layers,layers[1:]):
        for sign in (-1,1):face((x,sign*t,z),(y,sign*t,z),(y1,sign*t1,z1),(x1,sign*t1,z1))
        if not left and not d.mitre[0]:face((x,t,z),(x,-t,z),(x1,-t1,z1),(x1,t1,z1))
        if not right and not d.mitre[1]:face((y,t,z),(y,-t,z),(y1,-t1,z1),(y1,t1,z1))
    x,y,t,z=layers[0 if foot else -1]
    face((x,t,z),(x,-t,z),(y,-t,z),(y,t,z))
def foliage(left,right,depth):
    # Three folded leaves carved into a flared capital. The top and bottom
    # edges are shared with the projecting abacus and tapered neck.
    A,B=left[2],right[2];D,C=left[3],right[3]
    side=1 if depth>0 else -1
    loc=lambda u,v,z: ((A[0]+B[0])*.5+u*(B[0]-A[0])*.5,v*side,z)
    lobes=[loc(u,v,z) for u,v,z in ((-.53,.069,.604),(-.30,.042,.594),
                                  (0,.073,.607),(.30,.042,.594),(.53,.069,.604))]
    d.polygon([A]+lobes+[B])
    E=loc(0,.055,.584)
    for j,(a,b) in enumerate(zip([A]+lobes,lobes+[B])):
        face(a,b,D if j<2 else E if j<4 else C)
    face(D,lobes[1],E);face(E,lobes[3],C);face(D,E,C)
def curved(left,right,depth,carved=False):
    # Prismatic shaft, closing cleanly into the upper and lower collars.
    if carved:
        strip(left[:3],right[:3]);foliage(left,right,depth)
    else:strip(left[:4],right[:4])
    strip(left[6:],right[6:])
    peak=[((left[j][0]+right[j][0])*.5,depth,left[j][2]) for j in (4,5)]
    strip(left[4:6],peak);strip(peak,right[4:6])
    for i,j in [(4,3),(5,6)]:
        face(left[j],right[j],peak[i-4]);face(left[j],peak[i-4],left[i]);face(right[j],right[i],peak[i-4])
def rose(cx,h,R,small=False):
    # A rolled shoulder follows a round setting. The finer inner edge traces four lobes.
    n=7 if small else 10
    m=3 if small else 4
    def course(J,k):
        return [(cx+R*k*cos((i/J-.5)*pi/2),h+R*k*sin((i/J-.5)*pi/2)) for i in range(4*J)]
    rim=course(m-1,1)
    bead=course(m,.899 if small else .915)
    leaf=clover(cx,h,R*(.686 if small else .807),n)
    depth=.011 if small else .014
    for sign in (-1,1):
        edge=xz(rim,.022*sign)
        crest=xz(bead,(.030 if small else .0315)*sign)
        cut=[(px,sign*(depth+(.004 if small else .006)*max(0, (1-math.hypot(px-cx,pz-h)/R/.81)*1.75)),pz) for px,pz in leaf]
        if sign<0:reverse_cut=cut
        bridge(edge,crest);bridge(crest,cut)
        d.rounded.update(d.ix(p) for p in edge+crest+cut)
        d.roots.update(d.ix(p) for p in edge)
        for loop,side in ((edge,1.15),(crest,.025),(cut,-1.40)):
            for j,p in enumerate(loop):
                prev=loop[j-1];nxt=loop[(j+1)%len(loop)]
                X=nxt[2]-prev[2];Z=prev[0]-nxt[0]
                if loop is cut:
                    # Blend the radial shoulder into the rounded sides of the opening.
                    a0=math.atan2(Z,X);a1=math.atan2(p[2]-h,p[0]-cx)
                    X=.55*cos(a0)+.45*cos(a1);Z=.55*sin(a0)+.45*sin(a1)
                eased=side if loop is not cut else side*max(.24,min(1,(math.hypot(p[0]-cx,p[2]-h)/R-.32)*2.3))
                weight=eased/math.hypot(X,Z)
                u=X*weight
                a,b=((u,sign),(-sign,u),(-u,-sign),(sign,-u))[d.turn%4]
                d.tangents[d.ix(p)]=Vector((a,b,Z*weight)).normalized()
    strip(reverse_cut,cut,True)
    return rim
def run(a,b,N,left=True,right=True,turn=0,anchor=(0,0),mitre=(0,0)):
    d.loc=anchor;d.turn=turn;d.mitre=mitre;d.bounds=(a,b)
    moulding(a,b,plinth,left,right,True);moulding(a,b,cap,left,right,False)
    x0=a+(.18 if left else 0);x1=b-(.18 if right else 0);w=(x1-x0)/N
    inner=[(.082,.628),(.112,.702),(.199,.766),(.336,.825),(.5,.872)]
    outer=[(0,.628),(.029,.721),(.133,.798),(.288,.862),(.5,.900)]
    def both(p):return p+[(1-x,z) for x,z in p[-2::-1]]
    upper=both(inner);rim=both(outer)
    lancet=[(.082,.628),(.117,.645),(.151,.648),(.183,.634),(.171,.666),(.203,.692),(.265,.712)]
    arch=lancet+[(.53-x,z) for x,z in lancet[-2::-1]]
    arch[-3:]=[(.381,.639),(.422,.629),(.452,.595)]
    post=[(.452,.595),(.447,.581),(.461,.576),(.465,.563),(.465,.403),(.454,.394),(.454,.371)]
    center=post+[(1-x,z) for x,z in post[::-1]]
    top=arch+center[1:]+[(u+.5,z) for u,z in arch[1:]]
    shoulder=[(.082,.628),(.110,.622),(.110,.611),(.082,.577),(.070,.565),(.070,.419),(.091,.407),(.091,.371)]
    def points_on(offset,p):return [(x0+(offset+u)*w,z) for u,z in p]
    def aperture(line,kind):
        if kind==0:return [(x,.032 if z<.594 else .037,z) for x,z in line]
        if kind==1:return [(x,.032,z) for x,z in line]
    for i in range(N):
        segment=lambda pts:points_on(i,pts)
        edge=segment(upper);edge2=segment(rim)
        # Crest, deep hollow and outer bead share the same pointed section.
        def ring(t):
            return [(x+t*(y-x),z+t*(k-z)) for (x,z),(y,k) in zip(edge,edge2)]
        section=[(edge,.022),(ring(.21),.046),(ring(.46),.033),(ring(.78),.056),(edge2,.022)]
        leaf=rose(x0+(i+.5)*w,.761,.0865)
        root=segment(arch+[(1-u,z) for u,z in arch[::-1]])
        wing=[(.124,.659),(.179,.695),(.285,.719),(.262,.748),(.251,.770),(.168,.723)]
        lower_foil=segment([(.444,.668),(.556,.668),(.5,.64)])
        lights=[leaf,segment(wing),segment([(1-x,z) for x,z in wing]),lower_foil]
        for hole in lights[1:]:strip(xz(hole,-.022),xz(hole,.022),True)
        for f in [-1,1]:
            wallface(edge+root[-2:0:-1],f*.022,lights)
            for (A,da),(B,db) in zip(section,section[1:]):
                strip(xz(A,f*da),xz(B,f*db))

        # The pierced web rises to a projecting roll along each trefoil.
        # Reshape the shared boundary itself, including the backs of the cusps.
        # The first and last vertices meet the existing impost unaltered.
        beads={}
        # Undercut the paired cusps within the thicker enclosing arch.
        for Q in [arch,[(1-x,z) for x,z in arch[::-1]]]:
            L=segment(Q)
            sub=scale(L,(L[0][0]+L[-1][0])*.5,.616,.847,.743)
            sub[0]=L[0];sub[-1]=L[-1]
            for f in (-1,1):
                strip(xz(L,f*.022),xz(sub,0))
                for (X,Z),dep in zip(L,[.022,.027,.030,.031,.031,.030,.029,.030,.030,.026,.029,.027,.022]):
                    beads[d.ix((X,f*.022,Z))]=f*dep
        for f in (-1,1):
            for (X,Z),dep in zip(lower_foil,(.025,.025,.026)):
                beads[d.ix((X,f*.022,Z))]=f*dep
        for it,dep in beads.items():
            a0,b0,z0=d.v[it]
            along=dep-math.copysign(.022,dep)
            dy=[(0,along),(-along,0),(0,-along),(along,0)][d.turn]
            if along:
                moved=(round(a0+dy[0],7),round(b0+dy[1],7),z0)
                assert moved not in d.index
                del d.index[d.v[it]]
                d.v[it]=moved;d.index[moved]=it
        L=segment(post);P=segment([(1-x,z) for x,z in post])
        profile=[.022,.030,.020,.016,.016,.026,.032]
        for f in (-1,1):
            ledge=[[(x,f*v,z) for (x,z),v in zip(side,profile)] for side in (L,P)]
            curved([ledge[0][0]]+ledge[0],[ledge[1][0]]+ledge[1],f*.021)
        for Q in [L,P]:strip([(x,-v,z) for (x,z),v in zip(Q,profile)],[(x,v,z) for (x,z),v in zip(Q,profile)])
    # Spandrel lights over the common mullions.
    for j in range(N+1):
        cx=x0+w*j
        if j==0:A=[(cx,.900),(cx,.628)]
        else:A=points_on(j,[(-x,z) for x,z in outer[::-1]])
        if j==N:B=[(cx,.628),(cx,.900)]
        else:B=points_on(j,outer)
        little=[]
        if 0<j<N:
            little=[rose(cx,.841,.053,True)]
            vent=[(.098,.892),(.268,.892),(.147,.842)]
            little.extend([points_on(j,vent),points_on(j,[(-a,z) for a,z in vent]),points_on(j,[(-.033,.778),(.033,.778),(0,.737)])])
            for hole in little[1:]:strip(xz(hole,-.022),xz(hole,.022),True)
        for f in (-1,1):wallface(A+B[1:],f*.022,little)
        # Pair of profile sides, unbroken through the vertical centre.
        lower=[]
        if j>0:lower.extend([(cx-u*w,z) for u,z in shoulder[::-1]])
        else:lower.append((cx,.371))
        lower.append((cx,.628))
        if j<N:lower.extend([(cx+u*w,z) for u,z in shoulder])
        else:lower.append((cx,.371))
        # The raised hood's foot has its own upper-facing return at every spring.
        for f in (-1,1):
            ss=[.022,.068,.068,.044,.033,.033,.058,.032]
            ST=[(cx-u*w,f*v,z) for (u,z),v in zip(shoulder,ss)]
            EN=[(cx+u*w,f*v,z) for (u,z),v in zip(shoulder,ss)]
            if j==0:ST=[(cx,f*(.032+(.022-.032)*(z-.371)/.257),z) for u,z in shoulder]
            if j==N:EN=[(cx,f*(.032+(.022-.032)*(z-.371)/.257),z) for u,z in shoulder]
            if 0<j<N:curved(ST,EN,f*.043,True)
            else:strip(ST,EN)
            for sgn in ((-1,1) if 0<j<N else (1,) if j==0 else (-1,)):
                d.polygon([(cx+sgn*w*.082*(1-t),f*h,.628) for t,h in [(0,.022),(.21,.046),(.46,.033),(.78,.056),(1,.022)]])
        for sign in ((-1,1) if 0<j<N else (1,) if j==0 else (-1,)):
            S=[(cx+sign*u*w,z) for u,z in shoulder]
            strip([(x,-v,z) for (x,z),v in zip(S,ss)],[(x,v,z) for (x,z),v in zip(S,ss)])
        if (j==0 and not left and not d.mitre[0]) or (j==N and not right and not d.mitre[1]):
            face((cx,-.032,.371),(cx,.032,.371),(cx,.022,.628),(cx,.022,.900),(cx,-.022,.900),(cx,-.022,.628))
    # Top and bottom returns are cut around each post contact.
    narrow=[x0+j*w for j in range(N+1)]
    for j in range(N):
        x=narrow[j]
        for lo,hi in ((.091,.454),(.546,.909)):
            face((x+lo*w,.032,.371),(x+lo*w,-.032,.371),(x+hi*w,-.032,.371),(x+hi*w,.032,.371))
    for sign in (-1,1):
        face((x0,sign*.032,.371),(x0,sign*.064,.371),(x1,sign*.064,.371),(x1,sign*.032,.371))
        face((x0,sign*.022,.900),(x0,sign*.058,.900),(x1,sign*.058,.900),(x1,sign*.022,.900))
    d.loc=(0,0);d.turn=0;d.mitre=(0,0)
# Climbing arcade. Only the base and the upper mouldings are ruled along
# the grade. Each lancet has its own plumb opening, spring, cusps and round
# setting. A half bay against a socket has room for a single, wider light.
def socket_radius(r, kind):
    if kind == 'Rail':
        return 0
    return r if kind == 'Pier' else .092 + (r-.092)*.25


def rake(grade, kind, closed):
    left = socket_radius(.18,kind)
    right = .50
    def at(x,h,t):
        return x,t,h + grade*x

    # The socket at the pier follows the actual pitch at each course.
    for courses,foot in [(plinth,True),(cap,False)]:
        rows = []
        for h,r,t in courses:
            a = socket_radius(r,kind)
            rows.append([at(a,h,-t),at(right,h,-t),at(right,h,t),at(a,h,t)])
        for one,two in zip(rows,rows[1:]):
            for i in ((0,1,2) if closed else (0,2)):
                face(one[i],one[i+1],two[i+1],two[i])
        face(*rows[0 if foot else -1])
    # The two reveals meet planar returns on the sloping stone courses.
    for h,t,width in [(.371,.032,.064),(.9,.022,.058)]:
        for f in (-1,1):
            face(at(left,h,t*f),at(right,h,t*f),at(right,h,width*f),at(left,h,width*f))

    seam = [.371,.407,.419,.565,.577,.611,.622,.628,.9]
    ends = [(right,h) for h in seam]+[(left,h) for h in reversed(seam)]
    frame = [(x,h+grade*x) for x,h in ends]
    openings = []
    bays = 2 if kind == 'Rail' else 1
    width = (right-left)/bays
    for number in range(bays):
        x = left + (number+.5)*width
        y = grade*x
        # A higher light starts on the next step. Both imposts of each
        # individual light are level. The cusp is drawn in the vertical plane.
        half = min(.116, width*.37)
        def order(inset, crown, spring, toe):
            a = half-inset
            arch = [(-1,spring),(-.94,spring+.028),(-.78,spring+.045),
                    (-.57,spring+.031),(-.57,spring+.059),(-.42,crown-.025),
                    (-.22,crown-.008),(0,crown)]
            arch += [(-u,h) for u,h in arch[-2::-1]]
            L,R=x-a,x+a
            bottom = [(L,.371+grade*L+toe), (L,spring+y-.017),
                      (L-.004,spring+y-.012),(L-.004,spring+y)]
            back = [(R+.004,spring+y),(R+.004,spring+y-.012),
                    (R,spring+y-.017),(R,.371+grade*R+toe)]
            return bottom+[(x+u*a,y+h) for u,h in arch]+back
        # Hollow and raised outer fillet around an open trefoil.
        profiles = [(order(0,.697,.573,.014),.022),
                    (order(.009,.685,.567,.023),.050),
                    (order(.017,.675,.562,.032),.029),
                    (order(.023,.666,.555,.038),.037)]
        openings.append(profiles[0][0])
        for f in (-1,1):
            crown([xz(loop,t*f) for loop,t in profiles])
        final,t = profiles[-1]
        strip(xz(final,-t),xz(final,t),True)

        # Centre a true quatrefoil above each cusp.
        # Its edge clears the cap even at the full 1:1 grade.
        scale = .070 if abs(grade)>.75 else .073
        cx = x
        openings.append(rose(cx,.78+grade*cx,scale,True))
        # The hood stops on the imposts. Leave daylight around the round
        # light even on the low side of a steep pitch.
        def hood(points):
            return [(x+u,y+h) for u,h in points]+[(x-u,y+h) for u,h in points[-2::-1]]
        outer = hood([(-.120,.61),(-.119,.736),(-.083,.812),(-.046,.849),(0,.895)])
        inner = hood([(-.120,.61),(-.099,.730),(-.076,.808),(-.041,.843),(0,.869)])
        openings.append(outer+inner[-2:0:-1])
        for f in (-1,1):
            roll = [((a+b)/2,f*(.022 if a in (outer[0][0],outer[-1][0]) else .047),
                     (h+k)/2) for (a,h),(b,k) in zip(outer,inner)]
            strip(xz(outer,.022*f),roll)
            strip(roll,xz(inner,.022*f))

    for sign in (-1,1):
        wallface(frame,sign*.022,openings)
        # Widen the spring contact into the same socket as the level panel.
        for x,h in ends:
            if h>=.628:continue
            index = d.ix(at(x,h,sign*.022))
            original = d.v[index]
            target = at(x,h,sign*(.032-.010*(h-.371)/.257))
            target = tuple(round(a,7) for a in target)
            if target in d.index:
                other = d.index[target]
                d.f = [[other if i==index else i for i in group] for group in d.f]
            else:
                del d.index[original]
                d.index[target]=index
                d.v[index]=target
    if closed:
        face(*[at(right,h,f*t) for f,h,t in [(-1,.371,.032),(1,.371,.032),
             (1,.628,.022),(1,.9,.022),(-1,.9,.022),(-1,.628,.022)]])
# Export indexed corners. Preserve winding in the switch from Z-up to Y-up.
points={}
pieces={}
def draw(label,fn):
    global d
    d=Drawing()
    fn()
    return d.mesh(label)

def part(name,m,lo=-2,hi=4,origin=0):
    def clip(row,limit,sign):
        out=[]
        for a,b in zip(row[-1:]+row,row):
            s,t=(a[0]-limit)*sign,(b[0]-limit)*sign
            if s*t<0 and min(abs(s),abs(t))>1e-6:
                out.append(tuple(x+(y-x)*s/(s-t) for x,y in zip(a,b)))
            if t>=-1e-6:out.append(b)
        return out
    if hi<4:
        bm=bmesh.new()
        bm.from_mesh(m)
        for cut,lower in [(lo,True),(hi,False)]:
            bmesh.ops.bisect_plane(bm,geom=[*bm.verts,*bm.edges,*bm.faces],dist=1e-6,plane_co=(cut,0,0),plane_no=(1,0,0),clear_inner=lower,clear_outer=not lower)
        bm.to_mesh(m)
        bm.free()
        m.update()
        m.calc_loop_triangles()
    ids=[]
    for tri in m.loop_triangles:
        row=[(*m.vertices[v].co,*m.corner_normals[j].vector) for v,j in zip(tri.vertices,tri.loops)]
        row=clip(clip(row,lo,1),hi,-1)
        for j in range(2,len(row)):
            for i in (0,j,j-1):
                x,z,y,a,c,b=row[i]
                p=tuple(round(v,6) for v in (x-origin,y,z,a,b,c))
                ids.append(points.setdefault(p,len(points)))
    pieces[name]=ids
    return len(ids)//3

# index all turns against the same 4-sided pier
counts=[]
for mask in range(16):
    joins=[s for s in range(4) if mask>>s&1]
    m=draw('pier',lambda:pier(0,joins))
    counts.append(part('pier'+str(mask),m))
    part('post'+str(mask),draw('post',lambda:pier(0,joins,plain=True)))
# Half a two-block stone bay. Reuse the inner course through longer runs.
m=draw('bay',lambda:run(0,2,4))
end=part('end',m.copy(),0,.59)
through=part('through',m,.59,1,.59)
# A masonry abutment or the foot of a stair needs a finished return in
# place of the open half of a rose. The far end keeps the same thickness.
m=draw('abutment',lambda:run(0,.59,1,True,False))
part('closedEnd',m)
m=draw('abutment',lambda:run(0,1,2,True,False))
part('closedThrough',m,.59,1,.59)
print('pier:',counts,'arms:',end,through,'two-block section:',2*(counts[1]+end+through))
assert 2*(counts[1]+end+through)<=6600
def seam(name,x):
    return {(points_by_index[i][1],abs(points_by_index[i][2])) for i in pieces[name] if abs(points_by_index[i][0]-x)<.000001}
points_by_index=list(points)
assert seam('end',.59)==seam('through',0)==seam('through',.41)
# These are purpose-drawn sections. Hand, grade, socket and open/closed
# end change the shape of the opening as well as the raking courses.
for grade in (-1,-.5,.5,1):
    for kind in ('Rail','Post','Pier'):
        for closed in (False,True):
            name = ('rise' if grade>0 else 'fall')+('45' if abs(grade)==1 else '27')+kind+('Stop' if closed else '')
            part(name,draw(name,lambda:rake(grade,kind,closed)))
print('rakes',[(k,len(v)//3) for k,v in pieces.items() if k.startswith('rise45')])

# Open shoulders beside a raked section. Keep the entire impost, omit
# the stone cap on the shared face. A column or free end retains it.
points_by_index=list(points)
for name,x in [('End',.59),('Through',.41)]:
    closed = pieces['closed'+name]
    join = []
    for i in range(0,len(closed),3):
        tri = closed[i:i+3]
        if any(abs(points_by_index[j][0]-x)>.000001 for j in tri):
            join.extend(tri)
    pieces['join'+name]=join
    assert seam('join'+name,x)==seam('closedEnd',.59)
for name,ids in pieces.items():
    if name.startswith(('rise','fall')):
        grade = (1 if name.startswith('rise') else -1)*(.5 if '27' in name else 1)
        assert {(round(h-grade*.5,6),z) for h,z in seam(name,.5)}==seam('joinEnd',.59), name
steep=2*counts[1]+sum(len(pieces[hand+'45'+kind])//3 for hand in ('rise','fall') for kind in ('Pier','Rail'))
print('steep two-block section:',steep)
assert steep<=6600
target=Path(__file__).resolve().parents[1]/'src/main/resources/assets/erydon/meshes/gothic_wall.json'
target.write_text(json.dumps(dict(points=list(points),**pieces),separators=(',',':'))+'\n',encoding='utf-8',newline='\n')
