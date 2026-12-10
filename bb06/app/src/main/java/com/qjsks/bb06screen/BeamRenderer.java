package com.qjsks.bb06screen;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/*
 * 轻量 OpenGL ES 2.0 光束屏保，视觉参考 AOSP 经典动态壁纸 PhaseBeam（相位光束）。
 * 面向旧 GPU（如 Mali-400，仅 GLES2）与低内存设备，纯 client-side 顶点，零第三方依赖。
 */
public class BeamRenderer implements GLSurfaceView.Renderer {

    private static final String VERTEX_SHADER =
            "attribute vec2 aPos;" +
            "attribute vec3 aColor;" +
            "attribute float aSize;" +
            "varying vec3 vColor;" +
            "void main(){" +
            "  gl_Position = vec4(aPos, 0.0, 1.0);" +
            "  gl_PointSize = aSize;" +
            "  vColor = aColor;" +
            "}";

    private static final String FRAGMENT_SHADER =
            "precision mediump float;" +
            "varying vec3 vColor;" +
            "uniform float uPoint;" +
            "void main(){" +
            "  float a = 1.0;" +
            "  if(uPoint > 0.5){" +
            "    vec2 c = gl_PointCoord - vec2(0.5);" +
            "    float d = length(c);" +
            "    a = smoothstep(0.5, 0.0, d);" +
            "    a = a * a;" +
            "  }" +
            "  gl_FragColor = vec4(vColor * a, a);" +
            "}";

    private static final int FLOATS_PER_VERTEX = 6;
    private static final int BEAM_COUNT = 3;
    private static final int BEAM_SAMPLES = 48;
    private static final int PARTICLE_COUNT = 140;

    private int program;
    private int aPos;
    private int aColor;
    private int aSize;
    private int uPoint;

    private long startNs;
    private FloatBuffer buffer;
    private float[] particleSeed;

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        GLES20.glClearColor(0.0f, 0.015f, 0.06f, 1.0f);

        program = buildProgram();
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aColor = GLES20.glGetAttribLocation(program, "aColor");
        aSize = GLES20.glGetAttribLocation(program, "aSize");
        uPoint = GLES20.glGetUniformLocation(program, "uPoint");

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);

        Random rnd = new Random(20261210L);
        particleSeed = new float[PARTICLE_COUNT * 4];
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            particleSeed[i * 4] = rnd.nextFloat() * 2.0f - 1.0f;
            particleSeed[i * 4 + 1] = 0.03f + rnd.nextFloat() * 0.10f;
            particleSeed[i * 4 + 2] = rnd.nextFloat() * 2.0f;
            particleSeed[i * 4 + 3] = 0.35f + rnd.nextFloat() * 0.65f;
        }

        startNs = System.nanoTime();
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        float t = (System.nanoTime() - startNs) / 1_000_000_000.0f;

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glUseProgram(program);

        drawBeams(t);

        GLES20.glUniform1f(uPoint, 1.0f);
        drawParticles(t);
    }

    private void drawBeams(float t) {
        int verts = BEAM_SAMPLES * 2;
        ensureCapacity(verts);
        for (int b = 0; b < BEAM_COUNT; b++) {
            float baseY = -0.35f + b * 0.34f;
            float amp = 0.12f + 0.03f * b;
            float freq = 2.0f + b * 0.8f;
            float phase = t * (0.35f + 0.12f * b) + b * 1.7f;
            float width = 0.020f + 0.010f * (float) Math.sin(t * 0.8f + b);
            float cr = 0.25f + 0.10f * (b / (float) BEAM_COUNT);
            float cg = 0.75f;
            float cb = 1.0f;

            buffer.clear();
            for (int j = 0; j < BEAM_SAMPLES; j++) {
                float x = -1.0f + 2.0f * j / (BEAM_SAMPLES - 1);
                float yc = baseY
                        + amp * (float) Math.sin(freq * x * Math.PI + phase)
                        + 0.04f * (float) Math.sin(t * 0.6f + x * 3.0f);
                float glow = 1.0f - Math.abs((j - (BEAM_SAMPLES - 1) * 0.5f) / ((BEAM_SAMPLES - 1) * 0.5f));
                glow = 0.30f + 0.70f * glow;
                for (int k = 0; k < 2; k++) {
                    float y = yc + (k == 0 ? width * glow : -width * glow);
                    float ca = (k == 0 ? 1.0f : 0.5f) * glow;
                    put(x, y, cr * ca, cg * ca, cb * ca, 0.0f);
                }
            }
            buffer.position(0);
            bindAttribs();
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, verts);
        }
    }

    private void drawParticles(float t) {
        ensureCapacity(PARTICLE_COUNT);
        GLES20.glUniform1f(uPoint, 1.0f);
        buffer.clear();
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float bx = particleSeed[i * 4];
            float sp = particleSeed[i * 4 + 1];
            float ph = particleSeed[i * 4 + 2];
            float br = particleSeed[i * 4 + 3];

            float y = (ph + t * sp) % 2.0f;
            if (y < 0) y += 2.0f;
            y -= 1.0f;
            float x = bx + 0.06f * (float) Math.sin(t * 0.7f + ph * 6.2831f);
            float twinkle = 0.6f + 0.4f * (float) Math.sin(t * 2.0f + ph * 6.2831f);
            float c = br * twinkle;
            float size = 5.0f + 11.0f * br;
            put(x, y, 0.40f * c, 0.85f * c, 1.0f * c, size);
        }
        buffer.position(0);
        bindAttribs();
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, PARTICLE_COUNT);
    }

    private void ensureCapacity(int vertexCount) {
        int needed = vertexCount * FLOATS_PER_VERTEX;
        if (buffer == null || buffer.capacity() < needed) {
            buffer = ByteBuffer.allocateDirect(needed * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer();
        }
    }

    private void put(float x, float y, float r, float g, float b, float size) {
        buffer.put(x).put(y).put(r).put(g).put(b).put(size);
    }

    private void bindAttribs() {
        int stride = FLOATS_PER_VERTEX * 4;
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, stride, buffer);
        buffer.position(2);
        GLES20.glEnableVertexAttribArray(aColor);
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, stride, buffer);
        buffer.position(5);
        GLES20.glEnableVertexAttribArray(aSize);
        GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, stride, buffer);
    }

    private int buildProgram() {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        int[] status = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0);
        if (status[0] == 0) {
            throw new RuntimeException("link: " + GLES20.glGetProgramInfoLog(prog));
        }
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        return prog;
    }

    private int compileShader(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            throw new RuntimeException("compile: " + GLES20.glGetShaderInfoLog(shader));
        }
        return shader;
    }
}
