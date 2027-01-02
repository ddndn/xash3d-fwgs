/*
android_nosdl.c - android backend
Copyright (C) 2016-2019 mittorn

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.
*/
#include "platform/platform.h"
#include "input.h"
#include "client.h"
#include "sound.h"
#include "errno.h"
#include <pthread.h>
#include <sys/prctl.h>

#include <android/log.h>
#include <jni.h>
#if XASH_SDL
#include <SDL.h>
#endif // XASH_SDL

struct jnimethods_s
{
	JNIEnv *env;
	jobject activity;
	jclass actcls;
	jmethodID loadAndroidID;
	jmethodID getAndroidID;
	jmethodID saveAndroidID;
	jmethodID getWindowInsets, syncOverlay;
} jni;

void Android_Init( void )
{
	memset( &jni, 0, sizeof( jni ));

#if XASH_SDL
	jni.env = (JNIEnv *)SDL_AndroidGetJNIEnv();
	jni.activity = (jobject)SDL_AndroidGetActivity();
	jni.actcls = (*jni.env)->GetObjectClass( jni.env, jni.activity );
	jni.loadAndroidID = (*jni.env)->GetMethodID( jni.env, jni.actcls, "loadAndroidID", "()Ljava/lang/String;" );
	jni.getAndroidID = (*jni.env)->GetMethodID( jni.env, jni.actcls, "getAndroidID", "()Ljava/lang/String;" );
	jni.saveAndroidID = (*jni.env)->GetMethodID( jni.env, jni.actcls, "saveAndroidID", "(Ljava/lang/String;)V" );
	jni.syncOverlay = (*jni.env)->GetMethodID(jni.env,jni.actcls,"syncOverlay","([FJZ)[F");
	if((*jni.env)->ExceptionCheck(jni.env)) (*jni.env)->ExceptionClear(jni.env);
	jni.getWindowInsets = (*jni.env)->GetMethodID( jni.env, jni.actcls, "getWindowInsets", "()[F" );
#endif // !XASH_SDL
}

/*
========================
Android_GetNativeObject
========================
*/

void *Android_GetNativeObject( const char *name )
{
	if( !strcasecmp( name, "JNIEnv" ) )
	{
		return (void *)jni.env;
	}
	else if( !strcasecmp( name, "ActivityClass" ) )
	{
		return (void *)jni.actcls;
	}

	return NULL;
}

/*
========================
Android_GetAndroidID
========================
*/
const char *Android_GetAndroidID( void )
{
	static char id[32];

	if( !COM_StringEmpty( id ))
		return id;

	jstring resultJNIStr = (*jni.env)->CallObjectMethod( jni.env, jni.activity, jni.getAndroidID );
	const char *resultCStr = (*jni.env)->GetStringUTFChars( jni.env, resultJNIStr, NULL );
	Q_strncpy( id, resultCStr, sizeof( id ) );
	(*jni.env)->ReleaseStringUTFChars( jni.env, resultJNIStr, resultCStr );
	(*jni.env)->DeleteLocalRef( jni.env, resultJNIStr );

	return id;
}

/*
========================
Android_LoadID
========================
*/
const char *Android_LoadID( void )
{
	static char id[32];
	jstring resultJNIStr = (*jni.env)->CallObjectMethod( jni.env, jni.activity, jni.loadAndroidID );
	const char *resultCStr = (*jni.env)->GetStringUTFChars( jni.env, resultJNIStr, NULL );
	Q_strncpy( id, resultCStr, sizeof( id ) );
	(*jni.env)->ReleaseStringUTFChars( jni.env, resultJNIStr, resultCStr );
	(*jni.env)->DeleteLocalRef( jni.env, resultJNIStr );

	return id;
}

/*
========================
Android_SaveID
========================
*/
void Android_SaveID( const char *id )
{
	jstring JStr = (*jni.env)->NewStringUTF( jni.env, id );
	(*jni.env)->CallVoidMethod( jni.env, jni.activity, jni.saveAndroidID, JStr );
	(*jni.env)->DeleteLocalRef( jni.env, JStr );
}

/*
========================
Android_ShellExecute
========================
*/
void Platform_ShellExecute( const char *path, const char *parms )
{
#if XASH_SDL
	SDL_OpenURL( path );
#endif // XASH_SDL
}

/*
========================
Android_GetWindowInsets
========================
*/
void Android_GetWindowInsets( float insets[4] )
{
	jfloatArray result = (*jni.env)->CallObjectMethod( jni.env, jni.activity, jni.getWindowInsets );
	(*jni.env)->GetFloatArrayRegion( jni.env, result, 0, 4, insets );
	(*jni.env)->DeleteLocalRef( jni.env, result );
}

// Called on the SDL game thread. The UI exchanges numeric values only.
int Android_MenuExchange( float *data, int count, uint64_t id, int active );
int Android_MenuExchange( float *data, int count, uint64_t id, int active )
{
	JNIEnv *env=jni.env;
	if(!env || !jni.syncOverlay || !jni.activity) return 0;
	jfloatArray in=(*env)->NewFloatArray(env,count);
	jfloatArray out=NULL;
	int ok=0;
	if(in) {
		(*env)->SetFloatArrayRegion(env,in,0,count,data);
		if(!(*env)->ExceptionCheck(env))
			out=(jfloatArray)(*env)->CallObjectMethod(env,jni.activity,jni.syncOverlay,in,(jlong)id,(jboolean)active);
		if(!(*env)->ExceptionCheck(env) && out && (*env)->GetArrayLength(env,out)==count) {
			(*env)->GetFloatArrayRegion(env,out,0,count,data);
			ok=1;
		}
	}
	if((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); ok=0; }
	if(out) (*env)->DeleteLocalRef(env,out);
	if(in) (*env)->DeleteLocalRef(env,in);
#if !XASH_DEDICATED
	// The V5 Java overlay sends one numeric action on the SDL game thread.
	// Dispatch the dedicated local crosshair color action.
	enum { SETTINGS = 64, EXCHANGE_SIZE = SETTINGS + 36 + 72 + 4,
		ACTION_SLOT = SETTINGS + 2, ACTION_RANDOM_CROSSHAIR = 55 };
	if( ok && count == EXCHANGE_SIZE && data[ACTION_SLOT] == ACTION_RANDOM_CROSSHAIR )
	{
		data[ACTION_SLOT] = 0;
		Cmd_RunRandomCrosshairMenuCommand();
	}
#endif
	return ok;
}
