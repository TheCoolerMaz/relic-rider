"""Blender-only deform fixes for the surfer: Preserve Volume on her Armature modifier and a Corrective Smooth after it.
Usage: blender -b <in.blend> -P add_smooth_deform.py -- dqcs <out.blend>   (dq / cs for one of them)"""
import bpy, sys
mode=sys.argv[-2]; out=sys.argv[-1]
ob=bpy.data.objects["surfer"]
am=next(m for m in ob.modifiers if m.type=="ARMATURE")
if "dq" in mode: am.use_deform_preserve_volume=True
if "cs" in mode:
    cs=ob.modifiers.new("CorrectiveSmooth","CORRECTIVE_SMOOTH")
    cs.rest_source="ORCO"; cs.smooth_type="LENGTH_WEIGHTED"; cs.factor=0.5; cs.iterations=10; cs.use_pin_boundary=True
bpy.ops.wm.save_as_mainfile(filepath=out)
