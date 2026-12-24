#!/usr/bin/env python3
"""Rend les visuels 3D des annonces DEMO (produits et marques fictifs). Usage : python render_demo_products.py SORTIE [produit…]
Nécessite `pip install bpy`. Ce sont des illustrations de synthèse, jamais des photos de produits réels."""
import bpy, math, sys, os
from mathutils import Vector
from bpy_extras.object_utils import world_to_camera_view
OUT = sys.argv[1]; ONLY = sys.argv[2:]; RES = int(os.environ.get("RES", 1200)); SPP = int(os.environ.get("SPP", 40))
S = None

def mat(name, col, rough=.4, metal=0., coat=0., emit=0., trans=0., bump=None):
    m = bpy.data.materials.new(name); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]
    c = tuple(int(col[i:i+2], 16)/255 for i in (1, 3, 5)); c = tuple(x**2.2 for x in c)
    b.inputs["Base Color"].default_value = (*c, 1); b.inputs["Roughness"].default_value = rough; b.inputs["Metallic"].default_value = metal
    b.inputs["Coat Weight"].default_value = coat; b.inputs["Transmission Weight"].default_value = trans
    if emit: b.inputs["Emission Color"].default_value = (*c, 1); b.inputs["Emission Strength"].default_value = emit
    if bump:
        n = m.node_tree.nodes; t = n.new("ShaderNodeTexNoise"); t.inputs["Scale"].default_value = bump[0]; bp = n.new("ShaderNodeBump")
        bp.inputs["Strength"].default_value = bump[1]; m.node_tree.links.new(t.outputs["Fac"], bp.inputs["Height"]); m.node_tree.links.new(bp.outputs["Normal"], b.inputs["Normal"])
    return m
def grad(name, stops, axis=2, emit=1.0, rough=.15):
    """Dégradé pour les écrans allumés."""
    m = bpy.data.materials.new(name); m.use_nodes = True; n = m.node_tree.nodes; l = m.node_tree.links; b = n["Principled BSDF"]
    tc = n.new("ShaderNodeTexCoord"); sep = n.new("ShaderNodeSeparateXYZ"); r = n.new("ShaderNodeValToRGB"); w = n.new("ShaderNodeTexNoise"); w.inputs["Scale"].default_value = 1.3
    add = n.new("ShaderNodeMath"); add.operation = "MULTIPLY_ADD"; add.inputs[1].default_value = .7; sub = n.new("ShaderNodeMath"); sub.operation = "SUBTRACT"; sub.inputs[1].default_value = .35
    l.new(tc.outputs["Generated"], sep.inputs[0]); l.new(tc.outputs["Generated"], w.inputs["Vector"]); l.new(w.outputs["Fac"], add.inputs[0]); l.new(sep.outputs[axis], add.inputs[2]); l.new(add.outputs[0], sub.inputs[0]); l.new(sub.outputs[0], r.inputs[0])
    els = r.color_ramp.elements
    while len(els) < len(stops): els.new(.5)
    for e, (p, c) in zip(els, stops): e.position = p; e.color = (*[(int(c[i:i+2], 16)/255)**2.2 for i in (1, 3, 5)], 1)
    b.inputs["Base Color"].default_value = (0, 0, 0, 1); b.inputs["Roughness"].default_value = rough; l.new(r.outputs[0], b.inputs["Emission Color"]); b.inputs["Emission Strength"].default_value = emit
    return m
def fin(o, m, bev=0, seg=4, smooth=True):
    if m: o.data.materials.append(m)
    if bev:
        b = o.modifiers.new("b", "BEVEL"); b.width = bev; b.segments = seg; b.limit_method = "ANGLE"; b.harden_normals = False
    if smooth:
        for p in o.data.polygons: p.use_smooth = True
        w = o.modifiers.new("w", "WEIGHTED_NORMAL"); w.keep_sharp = True
    PRODUCT.append(o); return o
def box(x, y, z, sx, sy, sz, m, bev=.02, rot=(0, 0, 0), seg=4):
    bpy.ops.mesh.primitive_cube_add(size=1, location=(x, y, z), rotation=rot); o = bpy.context.object; o.scale = (sx, sy, sz)
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True); return fin(o, m, bev, seg)
def cyl(x, y, z, r, h, m, axis="z", bev=.01, n=64, r2=None):
    rot = {"z": (0, 0, 0), "x": (0, math.pi/2, 0), "y": (math.pi/2, 0, 0)}[axis] if isinstance(axis, str) else axis
    if r2 is None: bpy.ops.mesh.primitive_cylinder_add(radius=r, depth=h, vertices=n, location=(x, y, z), rotation=rot)
    else: bpy.ops.mesh.primitive_cone_add(radius1=r, radius2=r2, depth=h, vertices=n, location=(x, y, z), rotation=rot)
    return fin(bpy.context.object, m, bev, 3)
def tor(x, y, z, R, r, m, axis="z", rot=None):
    rot = rot or {"z": (0, 0, 0), "x": (0, math.pi/2, 0), "y": (math.pi/2, 0, 0)}[axis]
    bpy.ops.mesh.primitive_torus_add(major_radius=R, minor_radius=r, major_segments=96, minor_segments=20, location=(x, y, z), rotation=rot); return fin(bpy.context.object, m)
def text(s, x, y, z, size, m, rot=(math.pi/2, 0, 0), ext=.002, align="CENTER"):
    bpy.ops.object.text_add(location=(x, y, z), rotation=rot); o = bpy.context.object; o.data.body = s; o.data.size = size; o.data.extrude = ext; o.data.align_x = align; o.data.align_y = "CENTER"
    o.data.materials.append(m); PRODUCT.append(o); return o
def lathe(pts, m, x=0, y=0, z=0, n=72):
    v = []; f = []
    for i in range(n):
        a = 2*math.pi*i/n; v += [(x+r*math.cos(a), y+r*math.sin(a), z+h) for r, h in pts]
    k = len(pts)
    for i in range(n):
        for j in range(k-1): a = i*k+j; b = ((i+1) % n)*k+j; f.append((a, b, b+1, a+1))
    me = bpy.data.meshes.new("l"); me.from_pydata(v, [], f); me.validate(); o = bpy.data.objects.new("l", me); bpy.context.collection.objects.link(o)
    s = fin(o, m); s.modifiers.clear(); sd = s.modifiers.new("s", "SUBSURF"); sd.levels = sd.render_levels = 1; return s
def rotate_all(objs, ang, axis, pivot):
    from mathutils import Matrix
    M = Matrix.Translation(pivot) @ Matrix.Rotation(ang, 4, axis) @ Matrix.Translation(-Vector(pivot)); bpy.context.view_layer.update()
    for o in objs: o.matrix_world = M @ o.matrix_world

def smartphone():
    body = mat("b", "#1F4E79", .35, .6); black = mat("k", "#050608", .08, 0, 1); lens = mat("l", "#0A0D14", .05, 0, 1); ring = mat("r", "#C9D3DE", .2, 1); scr = grad("s", [(0, "#06263F"), (.45, "#0F7C8C"), (.75, "#F2B65A"), (1, "#FCE9C8")], emit=1.3); wh = mat("w", "#FFFFFF", .5, emit=1.5)
    box(0, 0, 1.02, .94, .085, 2.0, body, .042, seg=8); box(0, -.040, 1.02, .90, .012, 1.96, black, .005); box(0, -.047, 1.02, .865, .004, 1.90, scr, .001)
    text("09:41", 0, -.051, 1.62, .2, wh, ext=.0005); text("TUNISOUM", 0, -.051, 1.45, .055, wh, ext=.0005); cyl(0, -.05, 1.9, .018, .004, lens, "y", 0)
    box(-.27, .052, 1.72, .32, .03, .52, body, .014, seg=6)
    for z in (1.85, 1.60): cyl(-.27, .072, z, .095, .03, ring, "y", .006); cyl(-.27, .078, z, .078, .026, lens, "y", .004)
    cyl(-.05, .046, 1.85, .025, .01, wh, "y", 0); box(.475, 0, 1.35, .012, .03, .2, ring, .004); text("NOVA", .15, .0435, .5, .1, ring, rot=(math.pi/2, 0, math.pi), ext=.0005)
    return [(28, 8), (208, 8), (0, 2)]
def laptop():
    al = mat("al", "#B8BEC6", .32, .85); key = mat("k", "#15181C", .55); blk = mat("b", "#050608", .12, 0, 1); scr = grad("s", [(0, "#0B2A4A"), (.5, "#1C6E9E"), (.8, "#E88F5A"), (1, "#FFD9A8")], emit=1.2); pad = mat("p", "#A9B0B9", .25, .8); wh = mat("w", "#E9EDF2", .5)
    box(0, 0, .045, 2.6, 1.75, .07, al, .03, seg=6); box(0, .12, .078, 2.36, .86, .008, key, .01); box(0, -.6, .081, .95, .48, .004, pad, .01)
    for r in range(5):
        n = 14 if r < 4 else 0
        for i in range(n): box(-1.09+i*.1677, .46-r*.165, .088, .148, .138, .018, key, .012, seg=2)
    for x, w in ((-.95, .42), (-.55, .3), (0, .74), (.62, .42), (1.03, .26)): box(x, -.2, .088, w, .138, .018, key, .012, seg=2)
    k = len(PRODUCT); box(0, .87, .98, 2.6, .045, 1.75, al, .02, seg=6); box(0, .845, .98, 2.5, .01, 1.65, blk, .004); box(0, .839, 1.0, 2.42, .004, 1.52, scr, .001); text("NOVABOOK", 0, .8375, .18, .05, wh, ext=.0004); text("N", 0, .8935, 1.0, .3, pad, rot=(math.pi/2, 0, math.pi), ext=.0005)
    rotate_all(PRODUCT[k:], math.radians(-18), "X", (0, .87, .09)); cyl(0, .87, .085, .035, 2.2, key, "x", .005)
    for x in (.55, .3): box(-1.302, x, .05, .01, .13, .035, blk, .004)
    return [(28, 24), (-32, 30), (0, 55), (205, 18)]
def ssd():
    body = mat("b", "#20262E", .35, .7); lab = mat("l", "#0F5FA8", .5); wh = mat("w", "#FFFFFF", .6); gold = mat("g", "#D4A33C", .25, 1); blk = mat("k", "#0C0D0F", .5); st = mat("s", "#AAB2BC", .3, 1)
    box(0, 0, .08, 1.4, 2.0, .14, body, .035, seg=5); box(0, .15, .152, 1.24, 1.35, .004, lab, .001); text("NOVA S1", -.55, .55, .156, .2, wh, (0, 0, 0), align="LEFT"); text("SSD  1 To", -.55, .28, .156, .13, wh, (0, 0, 0), align="LEFT"); text("NV-S1-1T", -.55, -.35, .156, .08, wh, (0, 0, 0), align="LEFT")
    box(.12, -1.0, .07, .95, .06, .07, blk, .004)
    for i in range(22): box(-.3+i*.04, -1.02, .085, .02, .05, .01, gold, 0)
    for x in (-.6, .6):
        for y in (-.88, .88): cyl(x, y, .153, .035, .01, st, bev=.004, n=6)
    return [(24, 42), (-30, 32), (0, 80)]
def motor():
    b = mat("b", "#1D5C94", .42, .1, .3, bump=(60, .04)); st = mat("s", "#C8CED6", .18, 1); d = mat("d", "#133F68", .5); al = mat("a", "#BFC6CE", .35, 1); blk = mat("k", "#111418", .4); tx = mat("t", "#20262E", .6)
    cyl(0, 0, .85, .58, 1.5, b, "x", .02)
    for i in range(40):
        a = 2*math.pi*i/40
        if abs(math.sin(a)-1) < .12: continue
        box(0, .62*math.cos(a), .85+.62*math.sin(a), 1.42, .02, .12, b, .006, rot=(a-math.pi/2, 0, 0), seg=2)
    for x in (-.79, .79): cyl(x, 0, .85, .68, .12, b, "x", .03)
    cyl(.92, 0, .85, .36, .18, b, "x", .04); cyl(1.2, 0, .85, .11, .55, st, "x", .012); box(1.28, 0, .955, .32, .05, .04, al, .006)
    cyl(-1.04, 0, .85, .66, .42, d, "x", .07)
    for r in (.14, .26, .38, .5): tor(-1.25, 0, .85, r, .018, blk, "x")
    for i in range(6):
        a = math.pi*i/6; box(-1.25, 0, .85, .02, .025, 1.0, blk, .004, rot=(a, 0, 0))
    for y in (-.45, .45): box(0, y, .1, 1.35, .3, .1, b, .02); box(0, y*.9, .27, 1.05, .1, .36, b, .02)
    for x in (-.5, .5):
        for y in (-.52, .52): cyl(x, y, .16, .06, .05, st, n=6, bev=.006)
    box(-.05, 0, 1.6, .58, .5, .26, b, .04); box(-.05, 0, 1.75, .62, .54, .05, d, .02); cyl(-.05, -.3, 1.6, .075, .16, blk, "y", .01)
    for x in (-.3, .2):
        for y in (-.22, .22): cyl(x, y, 1.78, .025, .02, st, n=6, bev=.003)
    box(.25, -.70, .95, .62, .02, .36, al, .004); 
    for i, s in enumerate(("MOTEUR 3~  DEMO", "2,2 kW   400 V", "50 Hz   1500 tr/min")): text(s, .25, -.712, 1.05-i*.1, .062, tx, ext=.0005)
    return [(38, 14), (-42, 16), (0, 6)]
def tractor():
    g = mat("g", "#C8321F", .28, 0, .8); k = mat("k", "#16181B", .85, bump=(25, .15)); y = mat("y", "#EDE7DA", .4, .1, .3); gl = mat("gl", "#6E8794", .06, .2, 1); d = mat("d", "#25282D", .5, .3); li = mat("li", "#FFF6DC", .2, emit=2); st = mat("s", "#9AA2AC", .3, 1)
    def wheel(x, y0, R, w, hub):
        s = 1 if y0 > 0 else -1; tor(x, y0, R, R*.72, R*.28, k, "y").scale = (1, 1, w/(R*.56)); cyl(x, y0, R, R*.6, w*.7, y, "y", .02); cyl(x, y0+s*w*.32, R, R*.32, w*.3, hub, "y", .02)
        for i in range(8):
            a = 2*math.pi*i/8; cyl(x+R*.22*math.cos(a), y0+s*w*.48, R+R*.22*math.sin(a), .022, .03, st, "y", .003, n=6)
        for i in range(26):
            a = 2*math.pi*i/26
            for q in (-1, 1): box(x+R*.985*math.cos(a+q*.06), y0+q*w*.24, R+R*.985*math.sin(a+q*.06), .09*R, w*.5, .07*R, k, .008, rot=(0, -a, q*.5), seg=2)
    for q in (-1, 1): wheel(-.75, q*.72, .82, .42, g); wheel(1.25, q*.62, .5, .28, g)
    box(1.0, 0, 1.12, 1.35, .62, .56, g, .1, seg=6); box(1.66, 0, 1.05, .1, .5, .42, d, .03); box(.55, 0, .72, 1.9, .42, .34, d, .04); box(1.0, 0, 1.415, 1.0, .12, .02, d, .008)
    for q in (-1, 1):
        box(1.70, q*.17, 1.2, .05, .13, .1, li, .02); box(1.0, q*.315, 1.1, .7, .015, .2, d, .01); box(1.0, q*.32, 1.32, 1.0, .012, .035, y, .003)
        box(-.75, q*.66, 1.70, 1.25, .46, .07, g, .03, rot=(0, 0, 0)); box(-.2, q*.66, 1.5, .08, .46, .42, g, .03, rot=(0, .45, 0)); box(-1.32, q*.66, 1.52, .07, .46, .38, g, .03, rot=(0, -.45, 0))
        for x, r in ((-.05, .12), (-1.15, -.08)): box(x, q*.44, 2.02, .06, .06, 1.1, d, .015, rot=(0, r, 0))
        box(-.6, q*.445, 2.05, .98, .015, .8, gl, .01)
    box(-.6, 0, 1.45, 1.1, .85, .3, d, .04); box(.06, 0, 2.05, .02, .8, .85, gl, .01, rot=(0, -.12, 0)); box(-1.18, 0, 2.05, .02, .8, .85, gl, .01, rot=(0, .08, 0)); box(-.6, 0, 2.62, 1.4, 1.08, .12, g, .06, seg=6); box(-.65, 0, 1.75, .4, .45, .1, k, .04); box(-.85, 0, 2.0, .1, .45, .5, k, .04)
    cyl(.95, .22, 1.75, .04, .75, st, bev=.005); cyl(1.25, 0, .5, .06, 1.1, d, "y"); cyl(-.75, 0, .82, .12, 1.3, d, "y"); tor(-.2, 0, 1.92, .16, .018, k, rot=(0, -.6, 0))
    for q in (-1, 1): cyl(-.05, q*.4, 2.7, .05, .05, li, "x", .01)
    return [(-38, 12), (35, 14), (-90, 5), (145, 16)]
def breakers():
    w = mat("w", "#ECEEF0", .4, 0, .2); g = mat("g", "#C9CED4", .45); b = mat("b", "#1467B3", .35, 0, .4); t = mat("t", "#2A3038", .6); br = mat("br", "#C79A3E", .25, 1); r = mat("r", "#D2382B", .4)
    for i, a in enumerate(("C16", "C20", "C32")):
        x = (i-1)*.62; box(x, 0, .95, .59, .72, 1.8, w, .02); box(x, -.4, .95, .59, .16, .95, w, .02); box(x, -.485, .98, .3, .02, .42, g, .01); box(x, -.55, 1.03, .24, .16, .16, b, .03, rot=(.5, 0, 0)); text(a, x, -.482, 1.33, .12, t); text("230/400 V", x, -.482, .66, .055, t); box(x, -.482, .56, .3, .006, .035, r if i == 2 else b, 0)
        for z in (.18, 1.72): cyl(x, -.355, z, .1, .03, t, "y", .005); cyl(x, -.362, z, .08, .03, br, "y", .006); box(x, -.38, z, .11, .012, .018, t, 0)
    return [(28, 14), (-32, 18), (0, 4)]
def cable():
    r = mat("r", "#C62F24", .38, 0, .3); b = mat("b", "#1B62A8", .38, 0, .3); y = mat("y", "#D8B21F", .38, 0, .3); cu = mat("cu", "#C6723A", .25, 1); w = mat("w", "#F1F1EE", .5)
    for j, (m, x, y0, tilt) in enumerate(((r, -.75, .1, 0), (b, .75, .1, 0), (y, 0, -.55, 0))):
        for l in range(6):
            for q in range(4): tor(x, y0, .06+l*.105, .42+q*.075+(l % 2)*.03, .05, m)
        for a in (0, 2.1, 4.2): box(x+.54*math.cos(a), y0+.54*math.sin(a), .33, .42, .09, .7, w, .02, rot=(0, 0, a))
        cyl(x+.72, y0-.18, .1, .05, .35, m, (math.pi/2, 0, .3)); cyl(x+.77, y0-.40, .1, .03, .12, cu, (math.pi/2, 0, .3))
    return [(15, 38), (-25, 25), (0, 70)]
def washer():
    w = mat("w", "#F4F5F6", .25, 0, .6); d = mat("d", "#1B1F24", .2, 0, 1); ch = mat("c", "#C5CBD2", .12, 1); gl = mat("gl", "#2B3943", .04, .3, 1); disp = mat("di", "#37C6E8", .4, emit=3); g = mat("g", "#D8DCE0", .4); dr = mat("dr", "#8E979F", .3, 1)
    box(0, 0, 1.05, 1.5, 1.4, 2.0, w, .05, seg=6); box(0, -.705, 1.86, 1.42, .02, .28, g, .01); box(-.45, -.715, 1.86, .46, .02, .2, w, .01); cyl(.08, -.74, 1.86, .1, .09, ch, "y", .015); box(.45, -.718, 1.86, .42, .012, .15, d, .01); text("1:20", .45, -.727, 1.86, .1, disp)
    tor(0, -.72, .95, .5, .055, ch, "y"); tor(0, -.73, .95, .42, .06, d, "y"); lathe([(0, .16), (.2, .14), (.33, .06), (.37, 0)], gl).matrix_world = __import__("mathutils").Matrix.Translation((0, -.72, .95)) @ __import__("mathutils").Matrix.Rotation(math.pi/2, 4, "X"); cyl(0, -.70, .95, .4, .03, dr, "y")
    box(.5, -.79, .95, .07, .06, .22, ch, .02); text("NOVA 8 kg", -.45, -.727, 1.86, .07, d); box(-.55, -.705, .2, .22, .01, .16, g, .01)
    for x in (-.6, .6):
        for y in (-.55, .55): cyl(x, y, .03, .07, .06, d)
    return [(28, 12), (-30, 14), (0, 3)]
def tv():
    k = mat("k", "#0A0B0D", .25, .3, .5); st = mat("s", "#8D959E", .25, 1); scr = grad("s", [(0, "#0A1733"), (.35, "#0D5C84"), (.6, "#F0803C"), (.85, "#FFD37A"), (1, "#FFF3D6")], emit=1.4)
    box(0, 0, 1.2, 3.0, .07, 1.72, k, .012); box(0, -.037, 1.21, 2.95, .004, 1.66, scr, .001)
    for x in (-1, 1): box(x, 0, .17, .05, .1, .36, st, .01); box(x, 0, .02, .07, .75, .035, st, .012)
    box(0, .06, .85, 1.6, .08, .8, k, .03); text("NOVA", 0, -.041, .375, .035, st)
    return [(24, 6), (0, 3), (198, 8)]
def sardines():
    tin = mat("t", "#D9DDE2", .16, 1); lab = mat("l", "#0E5E9C", .4, 0, .4); red = mat("r", "#D43A2A", .4, 0, .4); wh = mat("w", "#FFFFFF", .5); car = mat("c", "#B98A5A", .85, bump=(40, .05)); 
    def can(x, y, z, r=0, m=lab):
        k = len(PRODUCT); box(0, 0, .16, 1.05, .64, .3, m, .145, seg=8); box(0, 0, .305, 1.06, .65, .02, tin, .01, seg=2); box(0, 0, .015, 1.06, .65, .02, tin, .01, seg=2)
        box(0, 0, .318, .9, .5, .006, m, .003); text("SARDINES", -.05, .06, .323, .13, wh, (0, 0, 0)); text("à l'huile d'olive · 125 g", -.05, -.09, .323, .05, wh, (0, 0, 0)); tor(.36, 0, .33, .06, .012, tin); text("SARDINES", 0, -.322, .16, .11, wh)
        rotate_all(PRODUCT[k:], r, "Z", (0, 0, 0)); 
        for o in PRODUCT[k:]: o.location += Vector((x, y, z))
    box(0, .75, .62, 2.2, .95, 1.2, car, .015); text("48 × 125 g", 0, .27, .75, .2, mat("p", "#5B3B1D", .9)); text("CARTON DEMO", 0, .27, .45, .11, bpy.data.materials["p"])
    can(-.65, -.35, 0); can(-.62, -.33, .32, .08, red); can(-.66, -.36, .64, -.06); can(.6, -.4, 0, -.25, red)
    return [(18, 20), (-24, 26), (0, 42)]
def oil():
    gl = mat("g", "#3E5A1E", .06, 0, .5, trans=.75); cap = mat("c", "#1E1E1C", .35); lab = mat("l", "#F6F1E4", .7); tx = mat("t", "#35501C", .6); go = mat("go", "#C49A3A", .25, 1)
    for x, y in ((-.62, .1), (0, -.18), (.62, .1)):
        lathe([(0, .02), (.24, .02), (.27, .05), (.27, 1.15), (.25, 1.3), (.12, 1.55), (.095, 1.65), (.095, 1.85), (0, 1.85)], gl, x, y); lathe([(.274, .3), (.276, .32), (.276, .98), (.274, 1.0)], lab, x, y); cyl(x, y, 1.9, .105, .2, cap); tor(x, y, 1.79, .1, .012, go)
        text("HUILE", x, y-.279, .82, .1, tx); text("D'OLIVE", x, y-.279, .7, .1, tx); text("1 L · DEMO", x, y-.279, .45, .055, tx); box(x, y-.279, .59, .2, .003, .01, go, 0)
    return [(12, 10), (-20, 14), (0, 28)]
def boards():
    m = mat("m", "#B98F62", .75, bump=(120, .05)); e = mat("e", "#8D6540", .9); w = mat("w", "#D8B98F", .6); oak = mat("o", "#8A5A33", .5, 0, .2); 
    n = oak.node_tree.nodes; wv = n.new("ShaderNodeTexWave"); wv.inputs["Scale"].default_value = .7; wv.inputs["Distortion"].default_value = 6; wv.inputs["Detail"].default_value = 4; wv.bands_direction = "Y"; rp = n.new("ShaderNodeValToRGB"); rp.color_ramp.elements[0].color = (.16, .07, .03, 1); rp.color_ramp.elements[1].color = (.33, .17, .08, 1)
    tc = n.new("ShaderNodeTexCoord"); oak.node_tree.links.new(tc.outputs["Object"], wv.inputs["Vector"]); oak.node_tree.links.new(wv.outputs["Fac"], rp.inputs[0]); oak.node_tree.links.new(rp.outputs[0], n["Principled BSDF"].inputs["Base Color"])
    for i in range(9): box((i % 2)*.03, (i % 3)*.02, .06+i*.095, 2.6, 1.5, .08, [m, w, m, oak, w, m, m, w, oak][i], .004, rot=(0, 0, [0, .01, -.012, .008, 0, .015, -.01, .005, 0][i]))
    return [(32, 22), (-28, 14), (10, 48)]
def bolts():
    z = mat("z", "#C3C9D0", .22, 1); y = mat("y", "#C9A24A", .25, 1)
    def bolt(x, y0, L, r, m, rz):
        k = len(PRODUCT); cyl(0, 0, L/2, r, L, m, bev=.01)
        for i in range(int(L*.62/.05)): tor(0, 0, .04+i*.05, r, .014, m)
        cyl(0, 0, L+.09, r*1.85, .2, m, n=6, bev=.02); cyl(0, 0, L-.02, r*2.1, .035, m, bev=.008); rotate_all(PRODUCT[k:], math.pi/2, "Y", (0, 0, 0)); rotate_all(PRODUCT[k:], rz, "Z", (0, 0, 0))
        for o in PRODUCT[k:]: o.location += Vector((x, y0, r*1.85*.9))
    bolt(-1.1, .55, 1.5, .15, z, .15); bolt(-1.0, 0, 1.5, .15, y, -.1); bolt(-.9, -.5, 1.2, .12, z, .25)
    for x, y0, m in ((.95, .5, z), (1.15, -.1, y), (.75, -.75, z)):
        cyl(x, y0, .12, .3, .24, m, n=6, bev=.03); tor(x, y0, .245, .165, .02, m); cyl(x, y0, .243, .15, .012, mat("k", "#1A1D21", .8), bev=0)
    for x, y0 in ((.2, -.95), (-.3, 1.0), (1.55, .45)): tor(x, y0, .03, .22, .05, z).scale = (1, 1, .4)
    return [(15, 38), (-25, 24), (0, 65)]
def solar():
    f = mat("f", "#D5DADF", .25, 1); c = mat("c", "#0B1B3D", .12, .2, 1); l = mat("l", "#AEB9C6", .3, 1); d = mat("d", "#22262B", .6)
    for i in range(6):
        for j in range(10): box((i-2.5)*.29, 0, .22+j*.29, .28, .012, .28, c, .012, seg=2)
    for i in range(6):
        for q in (-.09, 0, .09): box((i-2.5)*.29+q, -.008, 1.525, .004, .004, 2.86, l, 0)
    box(0, .012, 1.525, 1.76, .012, 2.92, d, 0)
    for x in (-.9, .9): box(x, 0, 1.525, .045, .08, 3.0, f, .006)
    for z in (.04, 3.01): box(0, 0, z, 1.845, .08, .045, f, .006)
    k = list(PRODUCT); rotate_all(k, math.radians(-22), "X", (0, 0, 0))
    for x in (-.7, .7): box(x, 1.05, 1.0, .05, .05, 2.1, f, .006, rot=(.16, 0, 0))
    return [(28, 8), (-28, 12), (150, 10)]
def table():
    w = mat("w", "#A8713F", .45, 0, .25); n = w.node_tree.nodes; wv = n.new("ShaderNodeTexNoise"); wv.inputs["Scale"].default_value = 3; mp = n.new("ShaderNodeMapping"); mp.inputs["Scale"].default_value = (.4, 5, 5); tc = n.new("ShaderNodeTexCoord"); rp = n.new("ShaderNodeValToRGB"); rp.color_ramp.elements[0].position = .3; rp.color_ramp.elements[1].position = .7; rp.color_ramp.elements[0].color = (.2, .085, .03, 1); rp.color_ramp.elements[1].color = (.45, .22, .09, 1)
    L = w.node_tree.links; L.new(tc.outputs["Object"], mp.inputs[0]); L.new(mp.outputs[0], wv.inputs["Vector"]); L.new(wv.outputs["Fac"], rp.inputs[0]); L.new(rp.outputs[0], n["Principled BSDF"].inputs["Base Color"])
    box(0, 0, 1.24, 2.8, 1.4, .09, w, .02)
    for x in (-1.2, 1.2):
        for y in (-.55, .55): box(x, y, .6, .12, .12, 1.2, w, .015)
    for y in (-.55, .55): box(0, y, 1.1, 2.3, .06, .2, w, .01)
    for x in (-1.2, 1.2): box(x, 0, 1.1, .06, 1.0, .2, w, .01)
    for x in (-.65, .65):
        box(x, -.95, .72, .62, .6, .06, w, .015)
        for a in (-.26, .26): box(x+a, -.72, .35, .06, .06, .7, w, .01); box(x+a, -1.2, .75, .06, .06, 1.5, w, .01)
        for z in (1.05, 1.25, 1.44): box(x, -1.2, z, .5, .035, .11, w, .01)
    return [(150, 16), (32, 18), (90, 10)]
def headset():
    k = mat("k", "#1C1F24", .45); a = mat("a", "#D8DDE3", .22, 1); p = mat("p", "#2A2E35", .85, bump=(80, .1)); r = mat("r", "#1779B8", .3, 0, .6)
    bpy.ops.curve.primitive_bezier_circle_add(radius=.86, location=(0, 0, 1.15), rotation=(math.pi/2, 0, 0))
    bpy.ops.object.delete()
    for i in range(41):
        t = math.pi*(i/40); box(.86*math.cos(t), 0, 1.05+.95*math.sin(t), .05, .26, .09, k, .02, rot=(0, -t, 0), seg=2)
        if 7 < i < 33: box(.80*math.cos(t), 0, 1.05+.88*math.sin(t), .07, .24, .09, p, .03, rot=(0, -t, 0), seg=3)
    for q in (-1, 1):
        box(q*.88, 0, .95, .035, .1, .42, a, .012); cyl(q*.86, 0, .62, .44, .16, k, "x", .05); cyl(q*.95, 0, .62, .34, .03, a, "x", .01); cyl(q*.965, 0, .62, .28, .02, r, "x", .008); tor(q*.74, 0, .62, .32, .11, p, "x")
    return [(32, 10), (-55, 8), (0, 5)]
def board():
    g = mat("g", "#0E6A63", .4, 0, .4); k = mat("k", "#121417", .45); s = mat("s", "#C9CFD6", .25, 1); go = mat("go", "#D6A840", .25, 1); w = mat("w", "#F2F4F5", .6); rd = mat("rd", "#35E07A", .3, emit=4)
    box(0, 0, .08, 2.7, 2.0, .06, g, .01); box(-1.2, .55, .25, .6, .5, .32, s, .02); box(-1.22, -.62, .22, .5, .34, .24, k, .02); box(.45, -.25, .15, .6, .6, .08, k, .01); text("NV-328", .45, -.25, .192, .1, w, (0, 0, 0)); box(-.3, .35, .14, .36, .24, .06, k, .008); cyl(-.35, -.35, .22, .11, .24, s); cyl(-.62, -.35, .22, .11, .24, s); box(-.35, 0, .13, .24, .1, .05, s, .02)
    for yy, xs in ((.88, range(-6, 17)), (-.88, range(0, 17))):
        x0 = [i*.075 for i in xs]; box((x0[0]+x0[-1])/2, yy, .2, x0[-1]-x0[0]+.09, .09, .2, k, .006)
        for x in x0: box(x, yy, .301, .035, .035, .002, go, 0)
    for x, y in ((-1.25, .93), (1.25, .8), (1.25, -.8), (-1.25, -.93)): cyl(x, y, .112, .06, .006, go, bev=0)
    for i in range(3): box(.15+i*.16, .3, .12, .06, .1, .03, [rd, w, w][i], .004)
    for i in range(8): box(.0+i*.13, .5, .12, .04, .07, .03, [k, s][i % 2], .004)
    for i in range(16): box(.17+(i % 8)*.08, -.58+.66*(i//8), .125, .025, .08, .01, s, 0)
    text("NOVA BOARD", .75, .62, .112, .1, w, (0, 0, 0))
    return [(25, 38), (-32, 28), (0, 78)]
def van():
    w = mat("w", "#F1F3F5", .25, 0, .7); b = mat("b", "#0F5FA8", .28, 0, .8); k = mat("k", "#17191C", .8); gl = mat("gl", "#22303A", .05, .3, 1); st = mat("s", "#B9C1C9", .3, 1); li = mat("l", "#FFF8E6", .2, emit=1.5); rd = mat("r", "#C92B20", .3)
    box(-.55, 0, 1.28, 2.6, 1.3, 1.6, w, .03); box(-.4, 0, .43, 3.4, 1.0, .12, k, .02); box(1.25, 0, .98, .95, 1.24, 1.05, b, .12, seg=6); box(1.72, 0, .62, .1, 1.2, .3, k, .04); box(1.60, 0, 1.24, .06, 1.08, .44, gl, .03, rot=(0, -.28, 0)); box(1.0, 0, 1.62, .75, 1.1, .2, b, .08, rot=(0, -.1, 0))
    for q in (-1, 1):
        box(1.28, q*.622, 1.22, .55, .012, .38, gl, .03); box(1.74, q*.44, .82, .05, .24, .14, li, .03); box(1.12, q*.63, .95, .14, .02, .035, st, .008); box(1.5, q*.72, 1.22, .06, .13, .22, k, .03); box(-1.86, q*.55, .62, .03, .12, .18, rd, .01)
        for x in (1.2, -1.15): tor(x, q*.5, .33, .24, .095, k, "y"); cyl(x, q*.52, .33, .2, .17, st, "y", .02); cyl(x, q*.6, .33, .08, .05, k, "y", .01)
    text("TRANSPORT CONNECT", -.55, -.653, 1.4, .19, b); text("DEMO", -.55, -.653, 1.1, .16, b); text("TRANSPORT CONNECT", -.55, .653, 1.4, .19, b, rot=(math.pi/2, 0, math.pi)); box(-1.86, 0, 1.28, .01, .012, 1.4, st, 0)
    return [(35, 10), (-32, 12), (0, 4)]
def fan_ac():
    w = mat("w", "#F5F6F7", .28, 0, .5); g = mat("g", "#D0D5DA", .4); k = mat("k", "#1C2025", .5); d = mat("d", "#3AC2E8", .4, emit=3)
    box(0, .1, 1.7, 2.6, .55, .78, w, .13, seg=8); box(0, -.16, 1.36, 2.35, .08, .1, k, .02); box(0, -.2, 1.40, 2.35, .03, .13, g, .012, rot=(.5, 0, 0)); text("18°", .95, -.18, 1.75, .13, d); text("NOVA AIR", -.9, -.18, 1.85, .08, mat("t", "#7A828B", .5))
    box(.2, .1, .5, 1.5, .6, .98, w, .04); cyl(.02, -.21, .5, .4, .02, k, "y")
    for r in (.08, .16, .24, .32, .4): tor(.02, -.225, .5, r, .01, g, "y")
    for i in range(6): box(.02, -.226, .5, .012, .012, .8, g, 0, rot=(0, math.pi*i/6, 0))
    for i in range(5): box(.72, -.205, .75-i*.07, .3, .012, .02, g, .004)
    return [(20, 8), (-26, 10), (0, 3)]
P = dict(smartphone=smartphone, laptop=laptop, ssd=ssd, motor=motor, tractor=tractor, breakers=breakers, cable=cable, washer=washer, tv=tv, sardines=sardines, oil=oil, boards=boards, bolts=bolts, solar=solar, table=table, headset=headset, board=board, van=van, aircon=fan_ac)

def scene():
    global S, PRODUCT
    PRODUCT = []; bpy.ops.wm.read_factory_settings(use_empty=True); S = bpy.context.scene; S.render.engine = "CYCLES"; c = S.cycles; c.samples = SPP; c.use_adaptive_sampling = True; c.adaptive_threshold = .03; c.use_denoising = True; c.max_bounces = 6; c.caustics_reflective = c.caustics_refractive = False
    S.render.resolution_x = S.render.resolution_y = RES; S.render.image_settings.file_format = "JPEG"; S.render.image_settings.quality = 95; S.view_settings.view_transform = "AgX"; S.view_settings.look = "AgX - High Contrast"; S.view_settings.exposure = .05; S.render.use_persistent_data = True
    W = bpy.data.worlds.new("w"); S.world = W; W.use_nodes = True; W.node_tree.nodes["Background"].inputs[0].default_value = (.82, .87, .93, 1); W.node_tree.nodes["Background"].inputs[1].default_value = .55
def studio(r, z0):
    """Fond continu, grande boîte à lumière principale, contre-jour et liseré."""
    f = mat("floor", "#DDE2E8", .7); rig = bpy.data.objects.new("rig", None); S.collection.objects.link(rig)
    prof = [(-60*r, 0), (4*r, 0)]+[(4*r+6*r*math.sin(a*math.pi/40), 6*r-6*r*math.cos(a*math.pi/40)) for a in range(1, 21)]+[(10*r, 60*r)]
    v = [(x, y, z) for y, z in prof for x in (-60*r, 60*r)]; me = bpy.data.meshes.new("cyc"); me.from_pydata(v, [], [(2*i, 2*i+1, 2*i+3, 2*i+2) for i in range(len(prof)-1)]); me.materials.append(f)
    for p in me.polygons: p.use_smooth = True
    cy = bpy.data.objects.new("cyc", me); S.collection.objects.link(cy); cy.parent = rig; cy.location = (0, 0, z0)
    for loc, e, sz, col in (((-3.2, -3.4, 4.6), 520, 3.2, (1, .97, .93)), ((4, -1.5, 2.6), 170, 3, (.9, .95, 1)), ((0.5, 4.5, 4.2), 420, 3, (1, 1, 1))):
        L = bpy.data.lights.new("a", "AREA"); L.energy = e*r*r/2.6; L.size = sz*r/1.6; L.color = col; o = bpy.data.objects.new("a", L); S.collection.objects.link(o); o.location = Vector(loc)*r/1.6; o.rotation_euler = (Vector((0, 0, r*.4))-o.location).to_track_quat("-Z", "Y").to_euler(); o.parent = rig
    return rig
def run(name):
    scene(); views = P[name](); bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get(); pts = []
    for o in PRODUCT:
        try: ev = o.evaluated_get(dg); pts += [ev.matrix_world @ Vector(b) for b in ev.bound_box]
        except ReferenceError: pass
    lo = Vector([min(p[i] for p in pts) for i in range(3)]); hi = Vector([max(p[i] for p in pts) for i in range(3)]); c = (lo+hi)/2; r = (hi-lo).length/2; rig = studio(r, lo.z); rig.location = (c.x, c.y, 0)
    cam = bpy.data.cameras.new("c"); cam.lens = 85; co = bpy.data.objects.new("c", cam); S.collection.objects.link(co); S.camera = co
    for i, (az, el) in enumerate(views):
        a = math.radians(az-90); e = math.radians(el); d = Vector((math.cos(a)*math.cos(e), math.sin(a)*math.cos(e), math.sin(e))); rig.rotation_euler = (0, 0, math.radians(az)); tgt = c.copy(); dist = r*6
        for _ in range(8):
            co.location = tgt+d*dist; co.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler(); bpy.context.view_layer.update(); uv = [world_to_camera_view(S, co, p) for p in pts]; x0, x1 = min(u.x for u in uv), max(u.x for u in uv); y0, y1 = min(u.y for u in uv), max(u.y for u in uv)
            size = 2*dist*math.tan(cam.angle/2); q = co.matrix_world.to_quaternion(); tgt += q @ Vector((((x0+x1)/2-.5)*size, ((y0+y1)/2-.5)*size, 0)); dist *= max(x1-x0, y1-y0)/.76
        S.render.filepath = f"{OUT}/{name}_{i+1}.jpg"; bpy.ops.render.render(write_still=True); print("OK", name, i+1, flush=True)
for n in (ONLY or P): run(n)
