#!/usr/bin/env python3
"""Actual surfaceless EGL/GLES pixel regression; no Android, browser or Gradle.

Only this test and /tmp/nokia* diagnostics are written. Production Java methods
are executed by a tiny javac exporter rather than parsing Java string literals.
HQX reference is independent CPU code following libretro hqx pass1/pass2 and its
original PNG LUT. xBR is compared with the original upstream lv2 GLSL, changing
only desktop syntax and the documented 2/3/4 scale constant for GLES2.

python3 runtime/jlmod/tests/test-presentation-shaders.py [--baseline-only]
Optional upstream files: /tmp/nokia-presentation-upstream/{hqx-pass1.glsl,
hqx-pass2.glsl,hq2x.png,hq3x.png,hq4x.png,xbr-lv2.glsl}.
JSON explicitly records unavailable reference coverage as skips, never passes.
"""
import argparse
import ctypes as C
import ctypes.util
import hashlib
import json
import math
import os
from pathlib import Path
import struct
import subprocess
import sys
import time
import traceback
import zlib

os.environ['LIBGL_ALWAYS_SOFTWARE'] = '1'
os.environ.setdefault('EGL_PLATFORM', 'surfaceless')
ROOT = Path(__file__).resolve().parents[3]
SOURCE = ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics'
OUT = Path('/tmp/nokia-presentation-pixel-diagnostics')
REPORT = Path('/tmp/nokia-presentation-pixels-0.1.15.json')
UPSTREAM = Path('/tmp/nokia-presentation-upstream')
FILTERS = ['nearest', 'linear', 'sharp', 'hq2x', 'hq3x', 'hq4x',
           'xbr2x', 'xbr3x', 'xbr4x', 'scanlines', 'dot', 'crt']
CHECKS = []
LIMITATIONS = []


def check(name, passed, **details):
    CHECKS.append(dict(name=name, passed=bool(passed), **details))
    print(('PASS ' if passed else 'FAIL ') + name, json.dumps(details)[:360], flush=True)


def skip(name, reason):
    CHECKS.append(dict(name=name, passed=None, skipped=True, reason=reason))
    print('SKIP ' + name + ': ' + reason, flush=True)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def png_write(path, width, height, rgba):
    def chunk(tag, data):
        return struct.pack('>I', len(data)) + tag + data + struct.pack('>I', zlib.crc32(tag + data))
    rows = b''.join(b'\0' + rgba[y * width * 4:(y + 1) * width * 4] for y in range(height))
    path.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0))
                     + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))


def png_read_rgba(path):
    """Minimal lossless RGBA8 PNG reader; no image package installation."""
    data = path.read_bytes()
    if not data.startswith(b'\x89PNG\r\n\x1a\n'):
        raise ValueError('Not PNG: ' + str(path))
    pos, idat = 8, bytearray()
    while pos < len(data):
        n = struct.unpack('>I', data[pos:pos + 4])[0]
        tag, payload = data[pos + 4:pos + 8], data[pos + 8:pos + 8 + n]
        pos += n + 12
        if tag == b'IHDR':
            w, h, depth, kind, compression, filtering, interlace = struct.unpack('>IIBBBBB', payload)
            if (depth, kind, compression, filtering, interlace) != (8, 6, 0, 0, 0):
                raise ValueError('Reference PNG must be noninterlaced RGBA8')
        elif tag == b'IDAT':
            idat.extend(payload)
    packed, stride, result, previous = zlib.decompress(idat), w * 4, bytearray(), bytearray(w * 4)
    for y in range(h):
        ft = packed[y * (stride + 1)]
        row = bytearray(packed[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
        for x in range(stride):
            a = row[x - 4] if x >= 4 else 0
            b = previous[x]
            c = previous[x - 4] if x >= 4 else 0
            if ft == 1: predictor = a
            elif ft == 2: predictor = b
            elif ft == 3: predictor = (a + b) // 2
            elif ft == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                predictor = a if pa <= pb and pa <= pc else b if pb <= pc else c
            elif ft == 0: predictor = 0
            else: raise ValueError('PNG filter ' + str(ft))
            row[x] = (row[x] + predictor) & 255
        result.extend(row)
        previous = row
    return w, h, bytes(result)


class GL:
    def __init__(self):
        self.e = C.CDLL(ctypes.util.find_library('EGL') or 'libEGL.so.1')
        self.g = C.CDLL(ctypes.util.find_library('GLESv2') or 'libGLESv2.so.2')
        I, U, F, P, S = C.c_int, C.c_uint, C.c_float, C.c_void_p, C.c_char_p
        self.egl = {}
        signatures = {
            'eglGetProcAddress': (P, [S]), 'eglInitialize': (U, [P, C.POINTER(I), C.POINTER(I)]),
            'eglChooseConfig': (U, [P, C.POINTER(I), C.POINTER(P), I, C.POINTER(I)]),
            'eglBindAPI': (U, [U]), 'eglCreateContext': (P, [P, P, P, C.POINTER(I)]),
            'eglCreatePbufferSurface': (P, [P, P, C.POINTER(I)]),
            'eglMakeCurrent': (U, [P, P, P, P]), 'eglGetError': (U, []),
            'eglQueryString': (S, [P, I]), 'eglDestroyContext': (U, [P, P]),
            'eglDestroySurface': (U, [P, P]), 'eglTerminate': (U, [P]),
        }
        for name, (restype, args) in signatures.items():
            f = getattr(self.e, name); f.restype = restype; f.argtypes = args
        platform = self.e.eglGetProcAddress(b'eglGetPlatformDisplayEXT')
        if not platform: raise RuntimeError('eglGetPlatformDisplayEXT unavailable')
        get_display = C.CFUNCTYPE(P, U, P, C.POINTER(I))(platform)
        self.display = get_display(0x31DD, None, None)
        major, minor = I(), I()
        self.require(self.e.eglInitialize(self.display, C.byref(major), C.byref(minor)), 'eglInitialize')
        self.egl_version = [major.value, minor.value]
        config, count = P(), I()
        attrs = (I * 13)(0x3033, 1, 0x3040, 4, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3038)
        self.require(self.e.eglChooseConfig(self.display, attrs, C.byref(config), 1, C.byref(count)) and count.value, 'eglChooseConfig')
        self.require(self.e.eglBindAPI(0x30A0), 'eglBindAPI')
        self.context = self.e.eglCreateContext(self.display, config, None, (I * 3)(0x3098, 2, 0x3038))
        self.require(self.context, 'eglCreateContext GLES2')
        self.surface = self.e.eglCreatePbufferSurface(self.display, config, (I * 5)(0x3057, 512, 0x3056, 512, 0x3038))
        self.require(self.surface, 'eglCreatePbufferSurface')
        self.require(self.e.eglMakeCurrent(self.display, self.surface, self.surface, self.context), 'eglMakeCurrent')
        signatures = {
            'glGetString': (S, [U]), 'glGetError': (U, []),
            'glCreateShader': (U, [U]), 'glShaderSource': (None, [U, I, C.POINTER(S), C.POINTER(I)]),
            'glCompileShader': (None, [U]), 'glGetShaderiv': (None, [U, U, C.POINTER(I)]),
            'glGetShaderInfoLog': (None, [U, I, C.POINTER(I), S]), 'glDeleteShader': (None, [U]),
            'glCreateProgram': (U, []), 'glAttachShader': (None, [U, U]), 'glLinkProgram': (None, [U]),
            'glGetProgramiv': (None, [U, U, C.POINTER(I)]), 'glGetProgramInfoLog': (None, [U, I, C.POINTER(I), S]),
            'glUseProgram': (None, [U]), 'glDeleteProgram': (None, [U]),
            'glGetAttribLocation': (I, [U, S]), 'glGetUniformLocation': (I, [U, S]),
            'glUniform1i': (None, [I, I]), 'glUniform1f': (None, [I, F]),
            'glUniform2f': (None, [I, F, F]), 'glUniformMatrix4fv': (None, [I, I, U, C.POINTER(F)]),
            'glVertexAttribPointer': (None, [U, I, U, U, I, P]), 'glEnableVertexAttribArray': (None, [U]),
            'glGenTextures': (None, [I, C.POINTER(U)]), 'glDeleteTextures': (None, [I, C.POINTER(U)]),
            'glActiveTexture': (None, [U]), 'glBindTexture': (None, [U, U]),
            'glTexParameteri': (None, [U, U, I]), 'glTexImage2D': (None, [U, I, I, I, I, I, U, U, P]),
            'glViewport': (None, [I, I, I, I]), 'glClearColor': (None, [F, F, F, F]), 'glClear': (None, [U]),
            'glDrawArrays': (None, [U, I, I]), 'glFinish': (None, []), 'glDisable': (None, [U]),
            'glReadPixels': (None, [I, I, I, I, U, U, P]), 'glPixelStorei': (None, [U, I]),
        }
        for name, (restype, args) in signatures.items():
            f = getattr(self.g, name); f.restype = restype; f.argtypes = args
        self.info = {'vendor': self.string(0x1F00), 'renderer': self.string(0x1F01),
                     'version': self.string(0x1F02), 'glsl': self.string(0x8B8C),
                     'egl_version': self.egl_version, 'requested_context_version': 2,
                     'platform': 'EGL_PLATFORM_SURFACELESS_MESA 0x31DD',
                     'software_forced': os.environ['LIBGL_ALWAYS_SOFTWARE'],
                     'oes_external_supported': 'GL_OES_EGL_image_external' in self.string(0x1F03).split()}
        self.g.glDisable(0x0BD0)  # DITHER; deterministic RGBA8 readback
        self.g.glDisable(0x0BE2)  # BLEND
        self.g.glPixelStorei(0x0CF5, 1)
        self.g.glPixelStorei(0x0D05, 1)

    def require(self, ok, label):
        if not ok: raise RuntimeError(label + ': EGL error ' + hex(self.e.eglGetError()))

    def string(self, key):
        return self.g.glGetString(key).decode()

    def compile(self, vertex, fragment):
        shaders = []
        for kind, source in [(0x8B31, vertex), (0x8B30, fragment)]:
            shader = self.g.glCreateShader(kind)
            encoded = source.encode(); text = C.c_char_p(encoded)
            self.g.glShaderSource(shader, 1, C.byref(text), None)
            self.g.glCompileShader(shader)
            status = C.c_int(); self.g.glGetShaderiv(shader, 0x8B81, C.byref(status))
            if not status.value:
                log = C.create_string_buffer(65536)
                self.g.glGetShaderInfoLog(shader, len(log), None, log)
                self.g.glDeleteShader(shader)
                raise RuntimeError(('vertex: ' if kind == 0x8B31 else 'fragment: ') + log.value.decode())
            shaders.append(shader)
        program = self.g.glCreateProgram()
        for shader in shaders: self.g.glAttachShader(program, shader)
        self.g.glLinkProgram(program)
        status = C.c_int(); self.g.glGetProgramiv(program, 0x8B82, C.byref(status))
        for shader in shaders: self.g.glDeleteShader(shader)
        if not status.value:
            log = C.create_string_buffer(65536)
            self.g.glGetProgramInfoLog(program, len(log), None, log)
            raise RuntimeError('link: ' + log.value.decode())
        return program

    def texture(self, width, height, rgba, unit=0, linear=False):
        tex = C.c_uint(); self.g.glGenTextures(1, C.byref(tex))
        self.g.glActiveTexture(0x84C0 + unit); self.g.glBindTexture(0x0DE1, tex.value)
        for param in (0x2801, 0x2800): self.g.glTexParameteri(0x0DE1, param, 0x2601 if linear else 0x2600)
        for param in (0x2802, 0x2803): self.g.glTexParameteri(0x0DE1, param, 0x812F)
        raw = C.create_string_buffer(rgba)
        self.g.glTexImage2D(0x0DE1, 0, 0x1908, width, height, 0, 0x1908, 0x1401, raw)
        return tex

    def draw(self, program, rgba, sw, sh, ow, oh, active=None, lut=None, linear=False,
             pixel_scale=1, flip=False, matrix=None, pixel_origin=(0,0), resolve=(0,0), external=False, grid=None):
        if max(ow, oh) > 512: raise ValueError('pbuffer bounded to 512')
        aw, ah = active or (sw, sh)
        tex = self.texture(sw, sh, rgba, linear=linear)
        if external:
            # Import the RGBA producer through EGLImage to execute the actual samplerExternalOES shader.
            P,U,I = C.c_void_p,C.c_uint,C.c_int
            def proc(name, result, *args):
                return C.CFUNCTYPE(result,*args)(self.e.eglGetProcAddress(name.encode()))
            create = proc('eglCreateImageKHR',P,P,P,U,P,C.POINTER(I))
            destroy = proc('eglDestroyImageKHR',U,P,P)
            bind_image = proc('glEGLImageTargetTexture2DOES',None,U,P)
            image = create(self.display,self.context,0x30B1,tex.value,(I*3)(0x30D2,1,0x3038))
            self.require(image, 'import texture into EGLImage')
            oes = U(); self.g.glGenTextures(1, C.byref(oes))
            self.g.glBindTexture(0x8D65,oes.value)
            for param in (0x2801,0x2800): self.g.glTexParameteri(0x8D65,param,0x2601 if linear else 0x2600)
            bind_image(0x8D65,image)
            destroy(self.display,image)
        table = self.texture(*lut, unit=1) if lut else None
        self.g.glUseProgram(program)
        for name in ('image', 'decal', 'Texture'):
            self.g.glUniform1i(self.g.glGetUniformLocation(program, name.encode()), 0)
        self.g.glUniform1i(self.g.glGetUniformLocation(program, b'hqLut'), 1)
        for name, x, y in [('size', sw, sh), ('extent', aw / sw, ah / sh),
                           ('TextureSize', sw, sh), ('InputSize', aw, ah), ('OutputSize', ow, oh)]:
            self.g.glUniform2f(self.g.glGetUniformLocation(program, name.encode()), x, y)
        if grid: self.g.glUniform2f(self.g.glGetUniformLocation(program,b'size'), *grid)
        sx, sy = pixel_scale if isinstance(pixel_scale, tuple) else (pixel_scale, pixel_scale)
        self.g.glUniform2f(self.g.glGetUniformLocation(program, b'displayPixelScale'), sx, sy)
        self.g.glUniform2f(self.g.glGetUniformLocation(program, b'displayPixelOrigin'), *pixel_origin)
        self.g.glUniform2f(self.g.glGetUniformLocation(program, b'resolveSpan'), *resolve)
        identity = (C.c_float * 16)(*(matrix or [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]))
        for name in ('matrix', 'MVPMatrix'):
            self.g.glUniformMatrix4fv(self.g.glGetUniformLocation(program, name.encode()), 1, 0, identity)
        v0, v1 = (ah / sh, 0) if flip else (0, ah / sh)
        vertices = (C.c_float * 16)(-1, -1, 0, v0, -1, 1, 0, v1,
                                             1, -1, aw / sw, v0, 1, 1, aw / sw, v1)
        for names, offset in [(('a_position', 'VertexCoord'), 0), (('a_texcoord0', 'TexCoord'), 8)]:
            for name in names:
                loc = self.g.glGetAttribLocation(program, name.encode())
                if loc >= 0:
                    self.g.glVertexAttribPointer(loc, 2, 0x1406, 0, 16, C.c_void_p(C.addressof(vertices) + offset))
                    self.g.glEnableVertexAttribArray(loc)
        self.g.glViewport(0, 0, ow, oh)
        self.g.glClearColor(0.937, 0, 0.937, 0)
        self.g.glClear(0x00004000)
        self.g.glDrawArrays(5, 0, 4)
        self.g.glFinish()
        buffer = (C.c_ubyte * (ow * oh * 4))()
        self.g.glReadPixels(0, 0, ow, oh, 0x1908, 0x1401, buffer)
        error = self.g.glGetError()
        self.g.glDeleteTextures(1, C.byref(tex))
        if external: self.g.glDeleteTextures(1, C.byref(oes))
        if table: self.g.glDeleteTextures(1, C.byref(table))
        if error: raise RuntimeError('GLES error ' + hex(error))
        return bytes(buffer)

    def close(self):
        self.e.eglMakeCurrent(self.display, None, None, None)
        self.e.eglDestroySurface(self.display, self.surface)
        self.e.eglDestroyContext(self.display, self.context)
        self.e.eglTerminate(self.display)


VERTEX = 'precision highp float;attribute vec2 a_position;attribute vec2 a_texcoord0;varying vec2 uv;void main(){gl_Position=vec4(a_position,0.,1.);uv=a_texcoord0;}'
COPY = 'precision highp float;varying vec2 uv;uniform sampler2D image;void main(){gl_FragColor=texture2D(image,uv);}'


def pixels(w, h, func):
    return bytes(c for y in range(h) for x in range(w) for c in func(x, y))


def nearest(rgba, sw, sh, ow, oh):
    return bytes(rgba[(y * sh // oh * sw + x * sw // ow) * 4 + c]
                 for y in range(oh) for x in range(ow) for c in range(4))


def compare(name, actual, expected, tolerance=1):
    errors = [abs(a - b) for a, b in zip(actual, expected)]
    maximum = max(errors, default=0)
    count = sum(value > tolerance for value in errors)
    check(name, len(actual) == len(expected) and count == 0,
          max_channel_error=maximum, channels_outside_tolerance=count, tolerance=tolerance,
          actual_sha256=sha(actual), expected_sha256=sha(expected))


def export_java(jdk):
    out = OUT / 'java-export'; out.mkdir(parents=True, exist_ok=True)
    helper = out / 'ExportPresentation.java'
    helper.write_text('''import java.nio.*; import java.nio.file.*; import java.lang.reflect.*;
public class ExportPresentation {
 public static void main(String[] a) throws Exception {
  Class<?> c=Class.forName("javax.microedition.lcdui.graphics.PresentationShaders"); Path p=Path.of(a[0]);
  Method v=c.getDeclaredMethod("vertex");v.setAccessible(true);Files.writeString(p.resolve("vertex.glsl"),(String)v.invoke(null));
  Method f=c.getDeclaredMethod("fragment",String.class,boolean.class,boolean.class);f.setAccessible(true);
  Method adaptive=c.getDeclaredMethod("fragment",String.class,boolean.class,boolean.class,boolean.class);adaptive.setAccessible(true);
  Method l=c.getDeclaredMethod("lookupRgba",String.class);l.setAccessible(true);
  for(String k:a[1].split(",")){
   for(boolean oes:new boolean[]{false,true})for(boolean transform:new boolean[]{false,true})
    Files.writeString(p.resolve(k+"-"+(oes?"oes":"2d")+"-"+transform+".glsl"),(String)f.invoke(null,k,oes,transform));
   if(k.startsWith("hq"))Files.writeString(p.resolve(k+"-adaptive.glsl"),(String)adaptive.invoke(null,k,true,true,true));
   if(k.startsWith("hq")){ByteBuffer b=((ByteBuffer)l.invoke(null,k)).duplicate();b.rewind();byte[] bytes=new byte[b.remaining()];b.get(bytes);Files.write(p.resolve(k+".rgba"),bytes);}
  }
  String[] keys=a[1].split(",");java.util.ArrayList<String> chains=new java.util.ArrayList<>();
  for(String x:keys)for(String y:keys)chains.add(x+"+"+y);
  for(String chain:new String[]{"hq2x+sharp+crt","xbr3x+sharp+crt","linear+dot+sharp",
     "crt+hq2x+linear","dot+crt+scanlines","hq2x+xbr2x+sharp"})chains.add(chain);
  StringBuilder plans=new StringBuilder();
  for(String chain:chains){
   var plan=javax.microedition.lcdui.graphics.PresentationRenderPlan.create(
     new javax.microedition.lcdui.graphics.PresentationPolicy(chain,1),8,8,72,72,4096);
   plans.append(chain).append("|").append(plan.appliedFilterChain).append("|");
   for(var pass:plan.passes)plans.append(pass.filter).append(":").append(pass.width).append(":")
     .append(pass.height).append(":").append(pass.output).append(":").append(pass.physical).append(",");
   plans.append("\\n");
  }
  Files.writeString(p.resolve("chain-plans.txt"),plans.toString());
 }
}
''')
    classes = out / 'classes'; classes.mkdir(exist_ok=True)
    files = [SOURCE / 'PresentationShaders.java', SOURCE / 'PresentationRenderPlan.java']
    if (SOURCE / 'PresentationPolicy.java').exists(): files.append(SOURCE / 'PresentationPolicy.java')
    command = [str(jdk / 'bin/javac'), '-encoding', 'UTF-8', '-d', str(classes), *map(str, files), str(helper)]
    proc = subprocess.run(command, text=True, capture_output=True)
    (out / 'javac.log').write_text(proc.stdout + proc.stderr)
    if proc.returncode: raise RuntimeError('javac: ' + proc.stderr)
    proc = subprocess.run([str(jdk / 'bin/java'), '-cp', str(classes), 'ExportPresentation', str(out), ','.join(FILTERS)], text=True, capture_output=True)
    (out / 'java.log').write_text(proc.stdout + proc.stderr)
    if proc.returncode: raise RuntimeError('Java exporter: ' + proc.stderr)
    check('real-java-compiled-and-methods-executed', True, source_sha256=sha(files[0].read_bytes()))
    return out


def hqx_cpu(rgba, w, h, factor, lut):
    """Independent implementation of original upstream pass1+pass2 equations."""
    lutw, luth, table = lut
    assert (lutw, luth) == (256, 16 * factor * factor)
    def rgb(x, y):
        x, y = max(0, min(w - 1, x)), max(0, min(h - 1, y))
        off = (y * w + x) * 4
        return tuple(rgba[off:off + 3])
    def yuv(color):
        r, g, b = (v / 255 for v in color)
        return (.299*r + .587*g + .114*b, -.169*r - .331*g + .5*b, .5*r - .419*g - .081*b)
    def diff(a, b):
        aa, bb = yuv(a), yuv(b)
        return any(abs(aa[i] - bb[i]) > threshold for i, threshold in enumerate((48/255, 7/255, 6/255)))
    patterns = {}
    for y in range(h):
        for x in range(w):
            ns = [rgb(x+dx, y+dy) for dy in (-1, 0, 1) for dx in (-1, 0, 1)]
            pattern = sum(int(diff(ns[4], ns[n])) << bit for bit, n in enumerate((0,1,2,3,5,6,7,8)))
            cross = sum(int(diff(ns[a], ns[b])) << bit for bit, (a,b) in enumerate(((3,1),(1,5),(7,3),(5,7))))
            patterns[x,y] = (pattern, cross)
    result = bytearray()
    for y in range(h*factor):
        for x in range(w*factor):
            sx, sy, fx, fy = x//factor, y//factor, x%factor, y%factor
            pattern, cross = patterns[sx,sy]
            offset = ((cross*factor*factor+fy*factor+fx)*256+pattern)*4
            weights = table[offset:offset+4]; total = sum(weights)
            if not total: raise AssertionError('Original LUT contains zero-sum fetched weights')
            dx = -1 if 2*fx+1 < factor else 1 if 2*fx+1 > factor else 0
            dy = -1 if 2*fy+1 < factor else 1 if 2*fy+1 > factor else 0
            colors = (rgb(sx,sy),rgb(sx+dx,sy+dy),rgb(sx+dx,sy),rgb(sx,sy+dy))
            result.extend(round(sum(weights[j]*colors[j][i] for j in range(4))/total) for i in range(3))
            result.append(255)
    return bytes(result)


def upstream_xbr(factor):
    source = (UPSTREAM / 'xbr-lv2.glsl').read_text()
    source = source.replace('#version 130', '').replace('#define XBR_SCALE 3.0', '#define XBR_SCALE ' + str(factor) + '.0')
    # Upstream writes RGB only, leaving alpha undefined. Set opaque alpha for
    # deterministic RGBA8 comparison; no reference RGB calculation is changed.
    source = source.replace('FragColor.xyz = res;', 'FragColor = vec4(res,1.0);')
    # GLES2 requires global initializers to be constant expressions; these are constants.
    for name in ('delta', 'delta_l', 'delta_u'):
        source = source.replace('vec4 ' + name + ' ', 'const vec4 ' + name + ' ')
    # GLES2 has no nonsquare matrices. Preserve exact dot products in dead small_details branch.
    for lhs, names in [('i4', ('I4','C1','A0','G5')), ('i5', ('I5','C4','A1','G0')), ('h5', ('H5','F4','B1','D0'))]:
        old = 'mul( mat4x3(' + ', '.join(names) + '), y_weight * Y )'
        new = 'vec4(' + ','.join('dot('+n+', y_weight * Y)' for n in names) + ')'
        source = source.replace(old, new)
    return ('precision highp float;\n#define VERTEX\n' + source,
            'precision highp float;\n#define FRAGMENT\n' + source)


def exercise(gl, exported):
    vertex = (exported / 'vertex.glsl').read_text()
    programs, luts = {}, {}
    for key in FILTERS:
        for transform in (False, True):
            source = (exported / (key+'-2d-'+str(transform).lower()+'.glsl')).read_text()
            try:
                p = gl.compile(vertex, source)
                programs[key, transform] = p
                check(key+'-2d-'+str(transform).lower()+'-compile-link', True)
            except Exception as exc:
                check(key+'-2d-'+str(transform).lower()+'-compile-link', False, error=str(exc))
        if gl.info['oes_external_supported']:
            for transform in (False, True):
                source = (exported / (key+'-oes-'+str(transform).lower()+'.glsl')).read_text()
                try:
                    p = gl.compile(vertex, source)
                    gl.g.glDeleteProgram(p)
                    check(key+'-oes-'+str(transform).lower()+'-compile-link-only', True)
                except Exception as exc:
                    check(key+'-oes-'+str(transform).lower()+'-compile-link-only', False, error=str(exc))
        if key.startswith('hq'):
            factor = int(key[2]); raw = (exported/(key+'.rgba')).read_bytes()
            check(key+'-LUT-dimensions', len(raw)==256*16*factor*factor*4, bytes=len(raw))
            luts[key] = (256,16*factor*factor,raw)
            original = UPSTREAM/(key+'.png')
            if original.exists():
                ref = png_read_rgba(original)
                compare(key+'-LUT-original-upstream-identical',raw,ref[2],0)
            else: skip(key+'-LUT-reference','upstream PNG unavailable')
    # One-texel lines on the edges of each output cell disappear with point sampling.
    # Every scale is presented at the same size. Check alpha, OES-like flip and padding.
    for scale in (2, 3, 4):
        w, h = 12 * scale, 8 * scale
        data = pixels(w+3, h+2, lambda x, y: (255, 0, 255, 255) if x>=w or y>=h else
                      (255 if x % scale == 0 else 0, 255 if y % scale == 0 else 0, 20*(y//scale), 255))
        for flip in (False, True):
            matrix = [1,0,0,0, 0,-1,0,0, 0,0,1,0, 0,h/(h+2),0,1] if flip else None
            actual = gl.draw(programs['nearest',flip], data, w+3, h+2, 12, 8, active=(w,h),
                             matrix=matrix, linear=True, resolve=(scale,scale))
            ref = pixels(12, 8, lambda x, y: (round(255/scale), round(255/scale), 20*(7-y if flip else y), 255))
            compare(f'resolve-{scale}x-lines-flip-{flip}', actual, ref, 1)
    for w,h in ((19,13), (35,23), (47,31)):
        data = pixels(w,h,lambda x,y: ((29*x+7*y)%256,(35*x+91*y)%256,(x+17*y)%256,255))
        def box(x,y):
            # Exact integer overlap in units of 1/12 and 1/8 input texel.
            totals = [0,0,0,0]
            for j in range(y*h//8, ((y+1)*h+7)//8):
                dy = min((j+1)*8,(y+1)*h) - max(j*8,y*h)
                for i in range(x*w//12, ((x+1)*w+11)//12):
                    dx = min((i+1)*12,(x+1)*w) - max(i*12,x*w)
                    for k in range(4): totals[k] += dx*dy*data[(j*w+i)*4+k]
            return tuple(round(c/(w*h)) for c in totals)
        actual = gl.draw(programs['nearest',False],data,w,h,12,8,linear=True,resolve=(w/12,h/8))
        compare(f'resolve-fractional-{w}-{h}', actual, pixels(12,8,box), 2)
    patterns = {
        'diagonal': pixels(8,8,lambda x,y: (238,211,65,255) if x>y else (17,42,93,255)),
        'low-contrast': pixels(8,8,lambda x,y: (108,112,116,255) if x>y else (100,104,108,255)),
        'asymmetric': pixels(8,8,lambda x,y: ((35+23*x)%256,(24+29*y)%256,(13+19*x+31*y)%256,255)),
        'corners': pixels(8,8,lambda x,y: ((247,70,25,255) if (x<2 and y<3) else (24,200,72,255) if x>5 else (25,61,235,255) if y>5 else (115,100,80,255))),
    }
    if gl.info['oes_external_supported'] and b'EGL_KHR_gl_texture_2D_image' in gl.e.eglQueryString(gl.display,0x3055):
        lcd = [nearest(patterns['diagonal'],8,8,19,19)]
        for scale in (2,3,4):
            key = f'hq{scale}x'
            side = 8*scale
            original = patterns['diagonal']
            repeated = nearest(original,8,8,side,side)
            oes = gl.compile(vertex,(exported/(key+'-oes-true.glsl')).read_text())
            output = gl.draw(oes,repeated,side,side,side,side,lut=luts[key],grid=(8,8),external=True)
            expected = gl.draw(programs[key,False],original,8,8,side,side,lut=luts[key])
            compare(f'fixed-grid-OES-{key}',output,expected,1)
            check(f'fixed-grid-OES-{key}-reconstructs-edges',output != repeated)
            gl.g.glDeleteProgram(oes)
            adaptive = gl.compile(vertex,(exported/(key+'-adaptive.glsl')).read_text())
            def reconstruct(data):
                return gl.draw(adaptive,data,side,side,side,side,lut=luts[key],grid=(8,8),external=True)
            result = reconstruct(repeated)
            compare(f'adaptive-bitmap-{scale}x',result,expected,1)
            lcd.append(gl.draw(programs['nearest',False],result,side,side,19,19,
                               linear=side>19,resolve=(side/19,side/19) if side>19 else (0,0)))
            check(f'adaptive-final-LCD-{scale}x',all(sum(a!=b for a,b in zip(lcd[-1],old))>30 for old in lcd[:-1]))
            hd = pixels(side,side,lambda x,y:(x*7,y*7,51,255))
            compare(f'adaptive-native-{scale}x',reconstruct(hd),hd,0)
            mixed = bytearray(repeated)
            # A one-producer-pixel-wide stroke in the middle of a repeated image.
            offset = 3*scale+1
            for y in range(side):
                start = 4*(y*side+offset)
                mixed[start:start+4]=bytes([255,0,0,255])
            output = reconstruct(bytes(mixed))
            check(f'adaptive-mixed-{scale}x',output != mixed and all(output[4*(y*side+offset):4*(y*side+offset)+4] == bytes([255,0,0,255]) for y in range(side)))
            gl.g.glDeleteProgram(adaptive)
            oes = gl.compile(vertex,(exported/'nearest-oes-true.glsl').read_text())
            matrix = [1,0,0,0, 0,-1,0,0, 0,0,1,0, 0,1,0,1]
            output = gl.draw(oes,expected,side,side,8,8,linear=True,resolve=(scale,scale),matrix=matrix,external=True)
            reference = gl.draw(programs['nearest',False],expected,side,side,8,8,linear=True,resolve=(scale,scale),flip=True)
            compare(f'OES-resolve-{scale}x-flip',output,reference,1)
            gl.g.glDeleteProgram(oes)
    else: skip('EGLImage-OES','EGLImage texture import unavailable')
    # Guest row zero is upload row zero, represented at readPixels row zero; no implicit flip.
    orientation = pixels(4,4,lambda x,y: ((240,30,20,255) if y<2 else (20,40,240,255)))
    padded = pixels(13,11,lambda x,y: tuple(patterns['asymmetric'][(y*8+x)*4:(y*8+x)*4+4]) if x<8 and y<8 else (255,0,255,255))
    tiles=[]
    for key in FILTERS:
        p = programs.get((key,False))
        if p is None: continue
        lut = luts.get(key)
        effect = key in ('scanlines','dot','crt')
        linear = key == 'linear'
        factor = int(key[-2]) if key.startswith(('hq','xbr')) else 3
        kwargs = dict(lut=lut,linear=linear,pixel_scale=1)
        for label, color in [('red',(255,0,0,255)),('gray',(173,173,173,255)),('color',(61,137,219,255))]:
            out = gl.draw(p,bytes(color)*6*5,6,5,42,35,**kwargs)
            if effect:
                alpha = all(out[i]==255 for i in range(3,len(out),4))
                nonblack = all(sum(out[i:i+3])>0 for i in range(0,len(out),4))
                check(key+'-constant-'+label+'-no-black-or-alpha-holes',alpha and nonblack,
                      minimum_rgb_sum=min(sum(out[i:i+3]) for i in range(0,len(out),4)))
            else: compare(key+'-constant-'+label,out,bytes(color)*42*35)
        out = gl.draw(p,orientation,4,4,24,24,**kwargs)
        bottom = out[(3*24+12)*4:(3*24+12)*4+3]
        top = out[(20*24+12)*4:(20*24+12)*4+3]
        check(key+'-guest-top-bottom-orientation',bottom[0]>bottom[2] and top[2]>top[0],
              row_zero_sample=list(bottom),last_row_sample=list(top))
        full = gl.draw(p,patterns['asymmetric'],8,8,48,48,**kwargs)
        pad = gl.draw(p,padded,13,11,48,48,active=(8,8),**kwargs)
        compare(key+'-valid-UV-padded-texture-edge-clamp',pad,full,2)
        for label, data in patterns.items():
            out = gl.draw(p,data,8,8,8*factor,8*factor,**kwargs)
            check(key+'-'+label+'-draw-opaque',all(out[i]==255 for i in range(3,len(out),4)),sha256=sha(out))
            if key=='nearest':compare('nearest-'+label+'-CPU-exact',out,nearest(data,8,8,8*factor,8*factor),0)
            if key.startswith('hq') and (UPSTREAM/(key+'.png')).exists():
                ref = hqx_cpu(data,8,8,factor,png_read_rgba(UPSTREAM/(key+'.png')))
                compare(key+'-'+label+'-upstream-CPU',out,ref,2)
            if label=='diagonal':
                png_write(OUT/(key+'-diagonal.png'),8*factor,8*factor,out)
                tiles.append((key,8*factor,8*factor,out))
        # applyTransform true with identity must preserve actual generated shader output.
        transform = programs.get((key,True))
        if transform is not None:
            out = gl.draw(transform,patterns['asymmetric'],8,8,48,48,**kwargs)
            compare(key+'-identity-texture-matrix',out,full,1)
            flip_matrix=[1,0,0,0,0,-1,0,0,0,0,1,0,0,1,0,1]
            transformed=gl.draw(transform,orientation,4,4,24,24,matrix=flip_matrix,**kwargs)
            flipped=gl.draw(p,orientation,4,4,24,24,flip=True,**kwargs)
            compare(key+'-vertical-texture-matrix-direction',transformed,flipped,1)
    # Bilinear sampling at texel centers is identical to nearest; at 2x only the
    # single edge transition is interpolated (no extra four-neighbor tent blur).
    edge = pixels(12,12,lambda x,y: (255,255,255,255) if x >= 6 else (0,0,0,255))
    for transform in (False, True):
        p = programs['linear',transform]
        aligned = gl.draw(p,edge,12,12,12,12,linear=True)
        compare('linear-native-texel-centers-'+str(transform),aligned,edge,0)
        enlarged = gl.draw(p,edge,12,12,24,24,linear=True)
        row = [enlarged[(12*24+x)*4] for x in range(24)]
        check('linear-only-one-edge-transition-'+str(transform),
              row[10] == 0 and 0 < row[11] < row[12] < 255 and row[13] == 255,
              edge_pixels=row[9:15])
        plain = gl.draw(programs['nearest',transform],edge,12,12,24,24)
        changed = sum(enlarged[i:i+3] != plain[i:i+3] for i in range(0,len(enlarged),4))
        check('linear-interpolates-edge-without-global-blur-'+str(transform),0 < changed <= 48,
              changed_pixels=changed)
    for key in ('dot','crt'):
        for transform in (False, True):
            out = gl.draw(programs[key,transform],bytes((200,200,200,255))*8*8,8,8,72,72)
            # Center area excludes the CRT vignette, measuring the mask itself.
            levels = [out[(y*72+x)*4] for y in range(24,36) for x in range(24,36)]
            check(key+'-visible-mask-'+str(transform),max(levels)-min(levels) >= 45,
                  darkest=min(levels),brightest=max(levels),contrast=max(levels)-min(levels))
            if key == 'crt':
                dominance = {max(range(3),key=lambda c:out[(30*72+x)*4+c]) for x in range(24,27)}
                spread = min(max(out[(30*72+x)*4:(30*72+x)*4+3])-
                             min(out[(30*72+x)*4:(30*72+x)*4+3]) for x in range(24,27))
                check('crt-three-rgb-phosphor-columns-'+str(transform),
                      dominance == {0,1,2} and spread >= 35,channel_spread=spread)
    # Exact independent upstream xBR fragment+vertex output at each promised integer factor.
    if (UPSTREAM/'xbr-lv2.glsl').exists():
        for factor in (2,3,4):
            key='xbr'+str(factor)+'x'
            if (key,False) not in programs:continue
            try:
                refprogram=gl.compile(*upstream_xbr(factor))
                check(key+'-upstream-reference-compile-link',True)
                for label,data in patterns.items():
                    out=gl.draw(programs[key,False],data,8,8,8*factor,8*factor)
                    ref=gl.draw(refprogram,data,8,8,8*factor,8*factor)
                    compare(key+'-'+label+'-upstream-GLSL',out,ref,2)
            except Exception as exc:
                check(key+'-upstream-reference',False,error=str(exc))
    else:skip('xbr-upstream-reference','upstream xbr-lv2.glsl unavailable')
    # Same output size: algorithms must use their own 2/3/4 factor, not aliases.
    for family in ('hq','xbr'):
        results=[]
        for factor in (2,3,4):
            key=family+str(factor)+'x'
            if (key,False) in programs:
                results.append(gl.draw(programs[key,False],patterns['diagonal'],8,8,96,96,lut=luts.get(key)))
        check(family+'-2-3-4-distinct-at-same-physical-size',len(results)==3 and len({sha(r) for r in results})==3,
              sha256=[sha(r) for r in results])
    for key in ('scanlines','dot','crt'):
        if (key,False) not in programs:continue
        p=programs[key,False]
        # Fixed physical viewport; scanline/mask periods cannot depend on guest resolution.
        small=gl.draw(p,bytes((200,200,200,255))*8*8,8,8,72,72,pixel_scale=1)
        large=gl.draw(p,bytes((200,200,200,255))*16*12,16,12,72,72,pixel_scale=1)
        compare(key+'-physical-pattern-independent-source-size',small,large,1)
        for scale in (1,2,3):
            out=gl.draw(p,bytes((200,200,200,255))*8*8,8,8,72,72,pixel_scale=scale)
            profile=[out[(y*72+35)*4] for y in range(24)]
            candidates=[]
            for period in range(1,13):
                if all(abs(profile[i]-profile[i+period])<=1 for i in range(len(profile)-period)):
                    candidates.append(period)
            if scale == 3:
                # A buffer pixel spanning three physical pixels cannot represent a
                # three-pixel mask. Production must render at physical resolution
                # with displayPixelScale=(1,1), rather than trying to repair aliasing.
                skip(key+'-scale-3-undersampling-diagnostic',
                     'Expected Nyquist limit for low-resolution buffer; production must use physical-size EGL output and (1,1). profile='+str(profile))
            else:
                check(key+'-scale-'+str(scale)+'-fine-periodic-rows',bool(candidates) and max(profile)-min(profile)>1,
                      first_period=candidates[0] if candidates else None,row_profile=profile)
    # Comparison sheet uses raw GL row ordering (guest top first); no browser involved.
    width,height=4*192,math.ceil(len(tiles)/4)*192
    sheet=bytearray(bytes((32,32,32,255))*width*height)
    for index,(key,w,h,data) in enumerate(tiles):
        scaled=nearest(data,w,h,176,176)
        ox,oy=(index%4)*192+8,(index//4)*192+8
        for y in range(176):
            start=((oy+y)*width+ox)*4
            sheet[start:start+176*4]=scaled[y*176*4:(y+1)*176*4]
    png_write(OUT/'filter-comparison.png',width,height,bytes(sheet))
    (OUT/'filter-comparison-order.json').write_text(json.dumps([t[0] for t in tiles],indent=2))
    for p in programs.values():gl.g.glDeleteProgram(p)


def exercise_chains(gl, export):
    """Execute production plans with production GLSL, including all ordered pairs.

    Each intermediate is read back and uploaded, rather than calling Android's
    PresentationPostProcessor. Host fake-GL tests cover its FBO binding contract.
    """
    vertex = (export / 'vertex.glsl').read_text()
    programs = {k: gl.compile(vertex, (export / (k+'-2d-false.glsl')).read_text()) for k in FILTERS}
    luts = {k: (256, 16*int(k[2])**2, (export / (k+'.rgba')).read_bytes())
            for k in FILTERS if k.startswith('hq')}
    data = pixels(8,8,lambda x,y: ((240,210,30,255) if x > y else (20,40,150,255))
                  if y < 4 else ((37+x*29+y*11)%256,(17+x*7+y*37)%256,
                                 (230+x*19-y*23)%256,255))
    results = {}
    for line in (export / 'chain-plans.txt').read_text().splitlines():
        chain, applied, encoded = line.split('|')
        stages = [entry.split(':') for entry in encoded.split(',') if entry]
        effect_keys = [s[0] for s in stages[:len(chain.split('+'))]]
        check('chain-plan-order-'+chain,applied == chain and effect_keys == chain.split('+'),
              effect_keys=effect_keys)
        rgba, sw, sh = data, 8, 8
        mask_started = False
        dimensions_ok = True
        for key, width, height, output, physical in stages:
            w, h = int(width), int(height)
            if key in ('dot','crt','scanlines'): mask_started = True
            if mask_started: dimensions_ok &= (w,h) == (72,72)
            rgba = gl.draw(programs[key],rgba,sw,sh,w,h,linear=key == 'linear',lut=luts.get(key))
            sw, sh = w, h
        check('chain-pixels-opaque-and-physical-mask-'+chain,
              dimensions_ok and (sw,sh) == (72,72) and all(a == 255 for a in rgba[3::4]),
              output_sha256=sha(rgba))
        results[chain] = rgba
    # These combinations must retain both effects, not just invoke the last shader.
    for chain in ('linear+crt','hq2x+dot','linear+sharp','hq2x+sharp+crt'):
        for key in (chain.split('+')[0],chain.split('+')[-1]):
            solo=gl.draw(programs[key],data,8,8,72,72,linear=key == 'linear',lut=luts.get(key))
            check('chain-not-just-'+key+'-'+chain,results[chain] != solo)
    check('chain-order-changes-actual-pixels',results['linear+sharp'] != results['sharp+linear'])
    check('chain-mask-before-reconstruction-remains-visible',
          len({results['crt+hq2x+linear'][i:i+3] for i in range(0,72*72*4,4)}) > 100)
    # Four representative actual outputs, at the same 72x72 display size.
    selected = ['linear+sharp','hq2x+dot','linear+crt','xbr3x+sharp+crt']
    sheet = bytearray(4*72*72*4)
    for n,key in enumerate(selected):
        for y in range(72):
            pos=(y*288+n*72)*4
            sheet[pos:pos+72*4]=results[key][y*72*4:(y+1)*72*4]
    png_write(OUT/'composite-comparison.png',288,72,bytes(sheet))
    (OUT/'composite-comparison-order.json').write_text(json.dumps(selected))
    # Java's final quad reverses FBO storage Y. Intermediate masks must compensate
    # their screen coordinates without reversing image UVs. Use a non-period-aligned
    # output height and letterbox origin so a mirrored/offset pattern cannot pass.
    copy = gl.compile(VERTEX, COPY)
    gray = bytes((128,128,128,255))
    for key in ('dot','crt','scanlines'):
        for ox,oy in ((0,0),(5,7)):
            direct = gl.draw(programs[key],gray,1,1,73,71,flip=True,pixel_origin=(ox,oy))
            intermediate = gl.draw(programs[key],gray,1,1,73,71,
                                   pixel_scale=(1,-1),pixel_origin=(ox,-oy-71))
            final = gl.draw(copy,intermediate,73,71,73,71,flip=True)
            compare('chain-java-intermediate-mask-phase-'+key+'-'+str(ox)+'-'+str(oy),
                    final,direct,1)
    gl.g.glDeleteProgram(copy)
    for p in programs.values(): gl.g.glDeleteProgram(p)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline-only',action='store_true')
    parser.add_argument('--jdk',default='/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')
    args=parser.parse_args()
    OUT.mkdir(parents=True,exist_ok=True)
    report={'test':'presentation-shaders-ctypes-surfaceless-EGL','source':str(SOURCE/'PresentationShaders.java'),
            'diagnostic_directory':str(OUT),'checks':CHECKS,'limitations':LIMITATIONS}
    gl=None
    try:
        gl=GL();report['renderer']=gl.info
        check('surfaceless-EGL-GLES2-context-pbuffer',True,**gl.info)
        expected = 'softpipe' if os.environ.get('GALLIUM_DRIVER') == 'softpipe' else 'llvmpipe'
        check('software-renderer-'+expected, expected in gl.info['renderer'].lower())
        copy=gl.compile(VERTEX,COPY)
        red=gl.draw(copy,bytes((255,0,0,255))*4,2,2,8,8)
        compare('baseline-red-readPixels',red,bytes((255,0,0,255))*64,0)
        pattern=pixels(4,3,lambda x,y:(40+x*60,30+y*70,20+x*8+y*10,255))
        actual=gl.draw(copy,pattern,4,3,12,9)
        compare('baseline-copy-CPU-nearest-orientation',actual,nearest(pattern,4,3,12,9),0)
        gl.g.glDeleteProgram(copy)
        LIMITATIONS.append('Host software EGL validates actual generated sampler2D GLSL and LUTs, not Android SurfaceTexture/OES image acquisition or handset GPU/driver behavior.')
        if not gl.info['oes_external_supported']:
            LIMITATIONS.append('Software renderer does not advertise GL_OES_EGL_image_external; OES variants are exported only, not compiled or rendered.')
            skip('Android-OES-end-to-end','No software external-OES extension or Android SurfaceTexture producer')
        else:
            skip('Android-OES-end-to-end','Host extension does not provide Android SurfaceTexture producer; EGLImage is tested separately when supported')
        if not args.baseline_only:
            if not (SOURCE/'PresentationShaders.java').exists():
                raise RuntimeError('PresentationShaders.java not present yet; baseline complete, rerun when production class is available')
            export=export_java(Path(args.jdk));exercise(gl,export);exercise_chains(gl,export)
    except Exception as exc:
        check('test-run-completion',False,error=str(exc),traceback=traceback.format_exc())
    finally:
        if gl:gl.close()
        report['summary']={'total':len(CHECKS),'passed':sum(c['passed'] is True for c in CHECKS),
                           'failed':sum(c['passed'] is False for c in CHECKS),
                           'skipped':sum(c['passed'] is None for c in CHECKS)}
        report['baseline_only']=args.baseline_only
        REPORT.write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n')
        print('REPORT',str(REPORT),json.dumps(report['summary']),flush=True)
    return 1 if report['summary']['failed'] else 0


if __name__=='__main__':
    sys.exit(main())
