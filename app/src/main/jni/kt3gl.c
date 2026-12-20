/*
 * EXT_multisampled_render_to_texture for the 3D renderer (io.kt3.game.GlExt).
 * On tiled GPUs (Adreno, Mali) the MSAA samples then stay in on-chip tile memory and only the
 * resolved pixels are written out, which makes 4x anti-aliasing almost free.
 */
#include <jni.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>

typedef void (GL_APIENTRY *FbTexMsFn)(GLenum target, GLenum attachment, GLenum textarget, GLuint texture, GLint level, GLsizei samples);
typedef void (GL_APIENTRY *RbMsFn)(GLenum target, GLsizei samples, GLenum internalformat, GLsizei width, GLsizei height);

static FbTexMsFn fbTexMs = 0;
static RbMsFn rbMs = 0;

JNIEXPORT jboolean JNICALL Java_io_kt3_game_GlExt_nInit(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    fbTexMs = (FbTexMsFn) eglGetProcAddress("glFramebufferTexture2DMultisampleEXT");
    rbMs = (RbMsFn) eglGetProcAddress("glRenderbufferStorageMultisampleEXT");
    return (fbTexMs != 0 && rbMs != 0) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_io_kt3_game_GlExt_nFbTexMs(JNIEnv *env, jclass cls, jint target, jint attachment, jint texTarget, jint tex, jint level, jint samples) {
    (void) env; (void) cls;
    if (fbTexMs) fbTexMs((GLenum) target, (GLenum) attachment, (GLenum) texTarget, (GLuint) tex, (GLint) level, (GLsizei) samples);
}

JNIEXPORT void JNICALL Java_io_kt3_game_GlExt_nRbMs(JNIEnv *env, jclass cls, jint target, jint samples, jint format, jint w, jint h) {
    (void) env; (void) cls;
    if (rbMs) rbMs((GLenum) target, (GLsizei) samples, (GLenum) format, (GLsizei) w, (GLsizei) h);
}
