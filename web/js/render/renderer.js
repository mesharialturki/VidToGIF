/**
 * GPU renderer: crops, zooms and mirrors a video frame, then applies the
 * colour look, vignette and film grain in a single WebGL pass.
 */

const VERTEX_SHADER = `
attribute vec2 aCorner;
varying vec2 vUV;
void main() {
  vUV = aCorner;
  gl_Position = vec4(aCorner.x * 2.0 - 1.0, 1.0 - aCorner.y * 2.0, 0.0, 1.0);
}`;

const FRAGMENT_SHADER = `
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUV;
uniform sampler2D uFrame;
uniform vec4 uCrop;        // x, y, width, height of the source area (0..1)
uniform mat3 uColor;
uniform vec3 uOffset;
uniform float uVignette, uGrain, uSeed, uMirror;
uniform vec2 uResolution;
uniform vec2 uTap;         // supersampling offset (a quarter output pixel)

float noise(vec2 p) {
  p = fract(p * vec2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}

void main() {
  vec2 uv = vUV;
  if (uMirror > 0.5) uv.x = 1.0 - uv.x;
  vec2 src = uCrop.xy + uv * uCrop.zw;

  // 4 samples smooth out shimmer when a large video is scaled down
  vec3 c = (texture2D(uFrame, src + vec2(-uTap.x, -uTap.y)).rgb +
            texture2D(uFrame, src + vec2( uTap.x, -uTap.y)).rgb +
            texture2D(uFrame, src + vec2(-uTap.x,  uTap.y)).rgb +
            texture2D(uFrame, src + vec2( uTap.x,  uTap.y)).rgb) * 0.25;

  c = uColor * c + uOffset;

  float edge = length(vUV - 0.5) * 1.4142;
  c *= 1.0 - uVignette * smoothstep(0.35, 1.05, edge) * 0.85;

  if (uGrain > 0.0) {
    c += (noise(floor(vUV * uResolution) + uSeed) - 0.5) * uGrain * 0.28;
  }
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}`;

const UNIFORMS = ["uFrame", "uCrop", "uColor", "uOffset", "uVignette", "uGrain", "uSeed", "uMirror", "uResolution", "uTap"];

export class Renderer {
  constructor() {
    this.canvas = document.createElement("canvas");
    this.canvas.width = this.canvas.height = 2;
    const options = { preserveDrawingBuffer: true, alpha: false, antialias: false, premultipliedAlpha: false };
    this.gl = this.canvas.getContext("webgl", options) || this.canvas.getContext("experimental-webgl", options);
    this.ok = false;
    if (!this.gl) return;
    try {
      this.setup();
      this.ok = true;
    } catch (error) {
      console.warn("WebGL unavailable, filters disabled:", error);
    }
  }

  setup() {
    const gl = this.gl;
    const compile = (type, source) => {
      const shader = gl.createShader(type);
      gl.shaderSource(shader, source);
      gl.compileShader(shader);
      if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(shader));
      return shader;
    };
    const program = gl.createProgram();
    gl.attachShader(program, compile(gl.VERTEX_SHADER, VERTEX_SHADER));
    gl.attachShader(program, compile(gl.FRAGMENT_SHADER, FRAGMENT_SHADER));
    gl.linkProgram(program);
    if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(program));
    gl.useProgram(program);

    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0, 0, 1, 0, 0, 1, 1, 1]), gl.STATIC_DRAW);
    const corner = gl.getAttribLocation(program, "aCorner");
    gl.enableVertexAttribArray(corner);
    gl.vertexAttribPointer(corner, 2, gl.FLOAT, false, 0, 0);

    this.texture = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, this.texture);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);

    this.uniforms = Object.fromEntries(UNIFORMS.map((name) => [name, gl.getUniformLocation(program, name)]));
    gl.uniform1i(this.uniforms.uFrame, 0);
  }

  resize(width, height) {
    if (!this.ok) return;
    if (this.canvas.width !== width || this.canvas.height !== height) {
      this.canvas.width = width;
      this.canvas.height = height;
    }
    this.gl.viewport(0, 0, width, height);
  }

  /**
   * Draws `source` into this.canvas. Returns false if the frame couldn't be read.
   * @param crop  { x, y, w, h } in 0..1 of the source frame
   * @param color result of buildColorTransform()
   */
  render(source, crop, color, { mirror = false, seed = 0 } = {}) {
    const { gl, uniforms: u } = this;
    const { width, height } = this.canvas;
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, this.texture);
    try {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
    } catch {
      return false;
    }
    gl.uniform4f(u.uCrop, crop.x, crop.y, crop.w, crop.h);
    gl.uniformMatrix3fv(u.uColor, false, color.matrix);
    gl.uniform3fv(u.uOffset, color.offset);
    gl.uniform1f(u.uVignette, color.vignette);
    gl.uniform1f(u.uGrain, color.grain);
    gl.uniform1f(u.uSeed, seed);
    gl.uniform1f(u.uMirror, mirror ? 1 : 0);
    gl.uniform2f(u.uResolution, width, height);
    gl.uniform2f(u.uTap, (crop.w / width) * 0.25, (crop.h / height) * 0.25);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    return true;
  }
}
