"""Renders the login planet (transparent sky, opaque globe) with Blender.

Units: 1 = screen width in the app. The image is 1.5 w wide, the globe radius is 1.7 w and the
top of the horizon sits 60/1080 w below the top edge. LoginScreen.kt relies on these.

usage: python render_planet.py out.webp
"""
import sys
import bpy

W, H, R, PAD = 1620, 1200, 1.7, 60 / 1080

bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene

bpy.ops.mesh.primitive_uv_sphere_add(segments=1024, ring_count=512, radius=R)
globe = bpy.context.object
bpy.ops.object.shade_smooth()

mat = bpy.data.materials.new("planet")
mat.use_nodes = True
nt = mat.node_tree
nt.nodes.clear()


def node(kind, **props):
    n = nt.nodes.new(kind)
    for k, v in props.items():
        setattr(n, k, v)
    return n


def link(a, b):
    nt.links.new(a, b)


def math(op, a, b=None):
    n = node("ShaderNodeMath", operation=op)
    for i, v in enumerate((a, b)):
        if v is None:
            continue
        if isinstance(v, (int, float)):
            n.inputs[i].default_value = v
        else:
            link(v, n.inputs[i])
    return n.outputs[0]


def lin(c):
    return tuple((v / 255 / 12.92 if v / 255 <= 0.04045 else ((v / 255 + 0.055) / 1.055) ** 2.4) for v in c) + (1.0,)


def ramp(fac, stops):
    n = node("ShaderNodeValToRGB")
    el = n.color_ramp.elements
    while len(el) < len(stops):
        el.new(0.5)
    for e, (pos, col) in zip(el, stops):
        e.position = pos
        e.color = lin(col)
    link(fac, n.inputs[0])
    return n.outputs[0]


def mix(fac, a, b, blend="MIX"):
    n = node("ShaderNodeMix", data_type="RGBA", blend_type=blend)
    if isinstance(fac, (int, float)):
        n.inputs[0].default_value = fac
    else:
        link(fac, n.inputs[0])
    for i, v in ((6, a), (7, b)):
        if isinstance(v, tuple):
            n.inputs[i].default_value = v
        else:
            link(v, n.inputs[i])
    return n.outputs[2]


def noise(scale, detail, rough, distort, coord):
    n = node("ShaderNodeTexNoise")
    n.inputs["Scale"].default_value = scale
    n.inputs["Detail"].default_value = detail
    n.inputs["Roughness"].default_value = rough
    n.inputs["Distortion"].default_value = distort
    link(coord, n.inputs["Vector"])
    return n.outputs["Fac"]


pos = node("ShaderNodeNewGeometry").outputs["Position"]

# ground: dark continents, then warm clouds
ground = ramp(noise(2.3, 12, 0.66, 0.5, pos), [(0.42, (16, 13, 12)), (0.52, (38, 28, 21)), (0.66, (66, 47, 33))])
cloud = ramp(noise(3.6, 15, 0.70, 1.3, pos), [(0.50, (0, 0, 0)), (0.62, (60, 60, 60)), (0.76, (235, 235, 235))])
cover = ramp(noise(1.5, 6, 0.55, 0.8, pos), [(0.42, (0, 0, 0)), (0.62, (255, 255, 255))])
surface = mix(math("MULTIPLY", cloud, cover), ground, lin((178, 134, 98)))

# light: strongest just under the horizon, fading downwards; even from left to right
sep = node("ShaderNodeSeparateXYZ")
link(pos, sep.inputs[0])
depth = math("SUBTRACT", R, sep.outputs["Y"])
light = ramp(depth, [(0.0, (255, 255, 255)), (0.12, (235, 235, 235)), (0.45, (185, 185, 185)), (1.0, (90, 90, 90))])
lit = mix(1.0, surface, light, "MULTIPLY")

# thin warm haze at the limb
nsep = node("ShaderNodeSeparateXYZ")
link(node("ShaderNodeNewGeometry").outputs["Normal"], nsep.inputs[0])
limb = math("POWER", math("SUBTRACT", 1.0, nsep.outputs["Z"]), 9.0)
final = mix(math("MINIMUM", math("MULTIPLY", limb, 0.8), 1.0), lit, lin((120, 84, 58)))

em = node("ShaderNodeEmission")
link(final, em.inputs["Color"])
out = node("ShaderNodeOutputMaterial")
link(em.outputs[0], out.inputs["Surface"])
globe.data.materials.append(mat)

cam = bpy.data.cameras.new("cam")
cam.type = "ORTHO"
cam.ortho_scale = 1.5
co = bpy.data.objects.new("cam", cam)
sc.collection.objects.link(co)
co.location = (0, R + PAD - (1.5 * H / W) / 2, 10)
sc.camera = co

sc.render.engine = "CYCLES"
sc.cycles.samples = 8
sc.cycles.use_denoising = False
sc.render.resolution_x, sc.render.resolution_y = W, H
sc.render.film_transparent = True
sc.view_settings.view_transform = "Standard"
s = sc.render.image_settings
s.file_format, s.color_mode, s.quality = "WEBP", "RGBA", 88
sc.render.filepath = sys.argv[-1]
bpy.ops.render.render(write_still=True)
