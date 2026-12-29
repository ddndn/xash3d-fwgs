/* V4 display settings. Included by cl_scrn.c. */
#include "graphics_v4.h"
#include "platform/platform.h"
#include <stdio.h>
#include <stdlib.h>
#if XASH_ANDROID && XASH_SDL
#include <jni.h>
#endif

static const struct { const char *name, *description; int def, min, max; } v4_settings[] = {
	{ "v4_camera", "Custom camera", 0, 0, 1 },
	{ "v4_fov", "Horizontal camera FOV", 90, 60, 120 },
	{ "v4_aspect", "Aspect ratio preset", 0, 0, 6 },
	{ "v4_ratio", "Custom aspect x100", 178, 100, 320 },
	{ "v4_tint", "Scene tint", 0, 0, 1 },
	{ "v4_tint_rgb", "Scene tint RGB", 12110335, 0, 16777215 },
	{ "v4_tint_alpha", "Tint opacity", 20, 0, 45 },
	{ "v4_exposure", "Scene exposure filter", 0, -30, 30 },
	{ "v4_fog", "Local fog", 0, 0, 1 },
	{ "v4_fog_rgb", "Fog RGB", 9279405, 0, 16777215 },
	{ "v4_fog_start", "Fog start units", 512, 128, 2048 },
	{ "v4_fog_distance", "Fog depth units", 2048, 256, 8192 },
	{ "v4_fps", "FPS indicator", 0, 0, 1 },
	{ "v4_ping", "Ping indicator", 0, 0, 1 },
	{ "v4_speed", "Speed indicator", 0, 0, 1 },
	{ "v4_hud_rgb", "Indicator RGB", 16777215, 0, 16777215 },
	{ "v4_hud_scale", "Indicator size percent", 100, 75, 150 },
	{ "v4_hud_pos", "Indicator position", 0, 0, 3 },
	{ "v4_rainbow_world", "Rainbow scene tint", 0, 0, 1 },
	{ "v4_rainbow_guide", "Rainbow framing guide", 0, 0, 1 },
	{ "v4_rainbow_cross", "Rainbow decorative crosshair", 0, 0, 1 },
	{ "v4_rainbow_speed", "Rainbow speed percent", 100, 20, 300 },
	{ "v4_training", "Local movement metrics", 0, 0, 1 },
	{ "v4_guide_size", "Framing guide size percent", 30, 10, 40 },
	{ "v4_model_spin", "Third-person spin", 0, 0, 1 },
	{ "v4_spin_speed", "Rotation speed", 90, 15, 360 },
	{ "v4_spin_direction", "Direction", 0, 0, 1 },
	{ "v4_model_tint", "Local player highlights", 0, 0, 1 },
	{ "v4_model_rgb", "Highlight color", 5297838, 0, 16777215 },
	{ "v4_sgs", "Ground strafe in local practice", 0, 0, 1 },
};

static float V4_Value( const char *name, float low, float high )
{
	float v = Cvar_VariableValue( name );
	return isfinite( v ) ? bound( low, v, high ) : low;
}

#if XASH_ANDROID && XASH_SDL
static void V4_OpenCustomizations_f( void )
{
	JNIEnv *env = (JNIEnv *)Android_GetNativeObject( "JNIEnv" );
	jclass cls = (jclass)Android_GetNativeObject( "ActivityClass" );
	if( !env || !cls ) return;
	jmethodID method = (*env)->GetStaticMethodID( env, cls, "openGraphicsCustomizations", "()V" );
	if( method ) (*env)->CallStaticVoidMethod( env, cls, method );
	if( (*env)->ExceptionCheck( env )) (*env)->ExceptionClear( env );
}
#endif

void V4_GraphicsInit( void )
{
	for( size_t i = 0; i < ARRAYSIZE( v4_settings ); ++i )
	{
		char value[32];
		Q_snprintf( value, sizeof( value ), "%d", v4_settings[i].def );
		Cvar_Get( v4_settings[i].name, value, FCVAR_ARCHIVE, v4_settings[i].description );
	}
	Cvar_Get( "v4_local_models", "0", FCVAR_READ_ONLY, "client-side model cosmetics available" );
	Cvar_Get( "v4_local_preview", "0", FCVAR_READ_ONLY, "internal local display preview state" );
#if XASH_ANDROID && XASH_SDL
	Cmd_AddRestrictedCommand( "customizations", V4_OpenCustomizations_f, "open display settings" );
#endif
}

void V4_GraphicsShutdown( void )
{
#if XASH_ANDROID && XASH_SDL
	Cmd_RemoveCommand( "customizations" );
#endif
}

void V4_GraphicsUpdate( void )
{
	qboolean models = cls.state == ca_active && !cls.demoplayback && !cl.background &&
		!cls.spectator && cls.signon == SIGNONS && cl.playernum >= 0 && cl.playernum < cl.maxclients;
	if( models != Cvar_VariableValue( "v4_local_models" ))
		Cvar_FullSet( "v4_local_models", models ? "1" : "0", FCVAR_READ_ONLY );
	// Gate preview fog separately from the saved preference.
	float local = cls.state == ca_active && cls.signon == SIGNONS &&
		!cls.demoplayback && !cl.background && !cls.spectator ? 1 : 0;
	if( local != Cvar_VariableValue( "v4_local_preview" ))
		Cvar_FullSet( "v4_local_preview", local ? "1" : "0", FCVAR_READ_ONLY );
#if XASH_ANDROID
	static double nextRead;
	static unsigned long long lastRevision;
	static qboolean initialized;
	const char *path = getenv( "XASH_V4_DISPLAY_CONFIG" );
	double now = Platform_DoubleTime();
	if( !path || !*path || now < nextRead ) return;
	nextRead = now + 0.5;
	FILE *f = fopen( path, "r" );
	if( !f ) return;

	/* Accept a single bounded, complete snapshot. Never execute imported text. */
	int values[ARRAYSIZE( v4_settings )];
	char data[1024], *s = data, *end;
	size_t n = fread( data, 1, sizeof( data ) - 1, f );
	fclose( f );
	if( n == sizeof( data ) - 1 ) return;
	data[n] = 0;
	long version = strtol( s, &end, 10 );
	if( version != 4 || s == end ) return;
	s = end;
	unsigned long long revision = strtoull( s, &end, 10 );
	if( s == end || revision == 0 || (initialized && revision == lastRevision) ) return;
	s = end;
	for( size_t i = 0; i < ARRAYSIZE( v4_settings ); ++i )
	{
		long v = strtol( s, &end, 10 );
		if( s == end || v < v4_settings[i].min || v > v4_settings[i].max ) return;
		values[i] = (int)v;
		s = end;
	}
	while( *s == ' ' || *s == '\n' || *s == '\r' || *s == '\t' ) ++s;
	if( *s ) return;
	for( size_t i = 0; i < ARRAYSIZE( v4_settings ); ++i )
	{
		char value[32];
		Q_snprintf( value, sizeof( value ), "%d", values[i] );
		Cvar_Set( v4_settings[i].name, value );
	}
	lastRevision = revision;
	initialized = true;
#endif
}

static void V4_Color( const char *name, rgba_t color, byte alpha )
{
	unsigned int rgb = (unsigned int)V4_Value( name, 0, 16777215 );
	MakeRGBA( color, (rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, alpha );
}

void V4_Rainbow( rgba_t color, float phase, byte alpha )
{
	float t = (float)fmod( host.realtime * V4_Value( "v4_rainbow_speed", 20, 300 ) / 100.0, 6.283185307 ) + phase;
	MakeRGBA( color, (byte)(127.5f + 127.5f * sinf( t )),
		(byte)(127.5f + 127.5f * sinf( t + 2.0943951f )),
		(byte)(127.5f + 127.5f * sinf( t + 4.1887902f )), alpha );
}

static void V4_Rect( float x, float y, float w, float h, const rgba_t color )
{
	ref.dllFuncs.FillRGBA( kRenderTransTexture, x, y, w, h, color[0], color[1], color[2], color[3] );
}

static qboolean V4_LocalPreview( void )
{
	return SV_Active() && cl.maxclients == 1 && !cls.demoplayback && !cl.background && !cls.spectator;
}

void V4_DrawDisplayFilter( void )
{
	/* Applied before HUD; keep the actual screen and touch coordinates native. */
	if( cl.background ) return;
	rgba_t color;
	if( V4_Value( "v4_tint", 0, 1 ) || V4_Value( "v4_rainbow_world", 0, 1 ) )
	{
		byte alpha = (byte)(V4_Value( "v4_tint_alpha", 0, 45 ) * 2.55f);
		if( V4_Value( "v4_rainbow_world", 0, 1 )) V4_Rainbow( color, 0, alpha );
		else V4_Color( "v4_tint_rgb", color, alpha );
		V4_Rect( 0, 0, refState.width, refState.height, color );
	}
	float exposure = V4_Value( "v4_exposure", -30, 30 );
	if( exposure )
	{
		byte gray = exposure > 0 ? 255 : 0;
		MakeRGBA( color, gray, gray, gray, (byte)(fabsf( exposure ) * 2.55f) );
		V4_Rect( 0, 0, refState.width, refState.height, color );
	}
}

static void V4_DrawComposition( void )
{
	if( cls.spectator || cl.intermission ) return;
	float x = refState.width * 0.5f, y = refState.height * 0.5f;
	rgba_t color;
	// Use the configured ring when the game already draws one.
	if( V4_Value( "v4_rainbow_guide", 0, 1 ) &&
		!(Cvar_VariableValue("z0h1xx3d_fov_circle") && (Cvar_VariableValue("z0h1xx3d_aimbot") ||
		Cvar_VariableValue("z0h1xx3d_silent_aim"))) )
	{
		float radius = Q_min( refState.width, refState.height ) * V4_Value( "v4_guide_size", 10, 40 ) / 200.0f;
		int segments = (int)bound( 96.0f, radius * 2.5f, 720.0f );
		for( int i = 0; i < segments; i++ )
		{
			float a = 6.283185307f * i / segments;
			V4_Rainbow( color, a, 200 );
			V4_Rect( x + cosf( a ) * radius, y + sinf( a ) * radius, 2, 2, color );
		}
	}
	if( V4_Value( "v4_rainbow_cross", 0, 1 ))
	{
		float scale = bound( 1.0f, refState.height / 540.0f, 4.0f );
		for( int i = 0; i < 4; i++ )
		{
			V4_Rainbow( color, i * 1.57f, 220 );
			float dx = i == 0 ? -12 : i == 1 ? 4 : -1;
			float dy = i == 2 ? -12 : i == 3 ? 4 : -1;
			V4_Rect( x+dx*scale, y+dy*scale, (i<2?8:2)*scale, (i<2?2:8)*scale, color );
		}
	}
}

void V4_DrawDiagnostics( void )
{
	static double stamp, sample, groundSince;
	static unsigned frames, count, head, airSamples, gains;
	static float fps, history[48], prevSpeed, contactMs;
	static qboolean previousGround, trainingActive;
	double now = Platform_DoubleTime();
	if( cls.state != ca_active || cl.background || cls.signon != SIGNONS )
	{
		stamp = sample = 0;
		frames = count = head = airSamples = gains = 0;
		fps = 0;
		trainingActive = false;
		return;
	}
	if( !stamp || now < stamp || now - stamp > 5.0 )
	{
		stamp = now; frames = 0; trainingActive = false;
	}
	frames++;
	if( now - stamp >= 1.0 )
	{
		fps = frames / (now - stamp);
		frames = 0; stamp = now;
	}
	float speed = hypotf( cl.simvel[0], cl.simvel[1] );
	if( !isfinite( speed )) speed = 0;
	qboolean training = V4_LocalPreview() && V4_Value( "v4_training", 0, 1 );
	qboolean ground = cl.local.onground != -1;
	if( training )
	{
		if( !trainingActive )
		{
			groundSince = now; previousGround = ground;
			contactMs = 0; head = count = airSamples = gains = 0; sample = 0;
		}
		if( ground && !previousGround ) groundSince = now;
		if( !ground && previousGround )
		{
			contactMs = (float)(now - groundSince) * 1000;
			airSamples = gains = 0;
		}
		previousGround = ground;
		if( now - sample >= 0.05 )
		{
			if( !ground && count ) { airSamples++; if( speed > prevSpeed + 0.1f ) gains++; }
			history[head] = speed; head = (head + 1) % ARRAYSIZE( history );
			if( count < ARRAYSIZE( history )) count++;
			prevSpeed = speed; sample = now;
		}
	}
	trainingActive = training;
	V4_DrawComposition();
	cl_font_t *base = Con_GetCurFont();
	if( !base || !base->valid ) return;
	cl_font_t font = *base;
	float scale = V4_Value( "v4_hud_scale", 75, 150 ) / 100.0f;
	font.scale *= scale;
	font.charHeight = Q_max( 1, (int)(font.charHeight * scale + 0.5f) );
	for( int i = 0; i < 256; ++i )
		font.charWidths[i] = (byte)bound( 0, (int)(font.charWidths[i] * scale + 0.5f), 255 );
	char lines[5][96]; int n = 0;
	if( V4_Value( "v4_fps", 0, 1 )) Q_snprintf( lines[n++], 96, fps > 0 ? "%.0f FPS" : "FPS --", fps );
	if( V4_Value( "v4_ping", 0, 1 ))
	{
		if( cls.demoplayback || cl.playernum < 0 || cl.playernum >= cl.maxclients || cl.playernum >= MAX_CLIENTS )
			Q_strncpy( lines[n++], "PING --", 96 );
		else Q_snprintf( lines[n++], 96, "%d ms", cl.players[cl.playernum].ping );
	}
	if( V4_Value( "v4_speed", 0, 1 ) && !cls.spectator )
		Q_snprintf( lines[n++], 96, "%.0f u/s", speed );
	if( training )
	{
		Q_snprintf( lines[n++], 96, "Ground contact %.0f ms", contactMs );
		Q_snprintf( lines[n++], 96, "Air gain samples %u%%", airSamples ? (unsigned)(100.0 * gains / airSamples) : 0 );
	}
	if( !n ) return;
	int w = 0, h = font.charHeight + 3;
	for( int i = 0; i < n; i++ )
	{
		int len = 0;
		CL_DrawStringLen( &font, lines[i], &len, NULL, 0 );
		w = Q_max( w, len );
	}
	if( training ) w = Q_max( w, 144 );
	w += 16;
	int total = n * h + 12 + (training ? 42 : 0);
	int pos = (int)V4_Value( "v4_hud_pos", 0, 3 );
	float x = Q_max( 4, pos & 1 ? refState.width - w - 12 : 12 );
	float y = Q_max( 4, pos & 2 ? refState.height - total - 12 : 12 );
	rgba_t fg, bg;
	V4_Color( "v4_hud_rgb", fg, 255 );
	MakeRGBA( bg, 14, 16, 22, 180 );
	V4_Rect( x, y, w, total, bg );
	for( int i = 0; i < n; ++i ) CL_DrawString( x + 8, y + 6 + i*h, lines[i], fg, &font, FONT_DRAW_FORCECOL );
	if( training && count )
	{
		float high = 1;
		for( unsigned i = 0; i < count; i++ ) high = Q_max( high, history[(head + ARRAYSIZE(history) - count + i) % ARRAYSIZE(history)] );
		float step = (w - 16.0f) / ARRAYSIZE(history);
		for( unsigned i = 0; i < count; i++ )
		{
			float v = history[(head + ARRAYSIZE(history) - count + i) % ARRAYSIZE(history)];
			float bar = 36 * v / high;
			V4_Rect( x + 8 + i*step, y + total - 6 - bar, Q_max( 1, step - 1 ), bar, fg );
		}
	}
}
