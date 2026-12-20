# A tiny native helper: OpenGL ES extension calls that android.opengl has no Java binding for.
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := kt3gl
LOCAL_SRC_FILES := kt3gl.c
LOCAL_CFLAGS := -O2 -Wall -Werror
LOCAL_LDLIBS := -lEGL -lGLESv3
include $(BUILD_SHARED_LIBRARY)
