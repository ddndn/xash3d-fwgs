/* V4 display settings. Included by cl_scrn.c. */
#include "graphics_v4.h"
#include "input.h"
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
	{ "v4_hud_scale", "Indicator size percent", 100, 75, 300 },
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
	{ "v4_sgs", "Ground strafe", 0, 0, 1 },
	{ "v4_cross_rgb", "Cross Rgb", 4255380, 0, 16777215 },
	{ "v4_cross_cycle", "Cross Cycle", 1, 0, 1 },
	{ "v4_cross_length", "Cross Length", 8, 1, 30 },
	{ "v4_cross_gap", "Cross Gap", 4, 0, 20 },
	{ "v4_cross_width", "Cross Width", 2, 1, 8 },
	{ "v4_cross_alpha", "Cross Alpha", 220, 20, 255 },
	{ "v4_cross_dot", "Cross Dot", 0, 0, 1 },
	{ "v4_cross_outline", "Cross Outline", 0, 0, 1 },
	{ "v4_vm", "Vm", 0, 0, 1 },
	{ "v4_vm_fov", "Vm Fov", 90, 50, 130 },
	{ "v4_vm_x", "Vm X", 0, -15, 15 },
	{ "v4_vm_y", "Vm Y", 0, -15, 15 },
	{ "v4_vm_z", "Vm Z", 0, -15, 15 },
	{ "v4_host_rate", "Hosted match speed in tenths", 10, 10, 100 },
	{ "v4_auto_shot", "auto shot", 0, 0, 1 },
	{ "v4_auto_reaction", "auto reaction", 0, 0, 1000 },
	{ "v4_auto_interval", "auto interval", 0, 0, 1000 },
	{ "v4_trigger_reaction", "trigger reaction", 0, 0, 1000 },
	{ "v4_online_rate", "Online speed request", 10, 10, 100 },
	{ "v4_designer", "Custom ESP renderer", 0, 0, 1 },
	{ "v4_frame", "Shape", 0, 0, 15 },
	{ "v4_frame_width", "Stroke", 17, 5, 60 },
	{ "v4_frame_arm", "Corner size", 24, 5, 50 },
	{ "v4_frame_alpha", "Border opacity", 240, 10, 255 },
	{ "v4_frame_fill", "Fill opacity", 20, 0, 180 },
	{ "v4_frame_cycle", "Rainbow border", 0, 0, 1 },
	{ "v4_frame_override", "Override team color", 0, 0, 1 },
	{ "v4_frame_rgb", "Box color", 6351085, 0, 16777215 },
	{ "v4_frame_pad", "Padding", 0, 0, 12 },
	{ "v4_path", "Line design", 0, 0, 15 },
	{ "v4_origin", "Start", 0, 0, 6 },
	{ "v4_anchor", "End", 0, 0, 2 },
	{ "v4_path_width", "Thickness", 14, 5, 60 },
	{ "v4_path_alpha", "Opacity", 195, 10, 255 },
	{ "v4_path_cycle", "Rainbow lines", 0, 0, 1 },
	{ "v4_path_edge", "Dark outline", 0, 0, 1 },
	{ "v4_path_dot", "Endpoint dot", 0, 0, 1 },
	{ "v4_path_curve", "Bend", 16, 2, 50 },
	{ "v4_lock_line", "Show target line", 0, 0, 1 },
	{ "v4_lock_path", "Line design", 0, 0, 15 },
	{ "v4_lock_rgb", "Line color", 16729692, 0, 16777215 },
	{ "v4_lock_cycle", "Rainbow line", 0, 0, 1 },
	{ "v4_lock_width", "Thickness", 18, 5, 60 },
	{ "v4_lock_alpha", "Opacity", 245, 10, 255 },
	{ "v4_lock_mark", "Marker", 0, 0, 3 },
	{ "v4_lock_size", "Marker radius", 6, 2, 24 },
	{ "v4_ret_shape", "Shape", 0, 0, 13 },
	{ "v4_ret_angle", "Rotation", 0, 0, 359 },
	{ "v4_ret_spin", "Spin", 0, 0, 360 },
	{ "v4_ret_radius", "Radius", 9, 2, 36 },
	{ "v4_ret_dot", "Dot size", 2, 1, 16 },
	{ "v4_ret_edge", "Outline width", 1, 1, 5 },
	{ "v4_ret_edge_rgb", "Outline color", 0, 0, 16777215 },
	{ "v4_ret_x", "Horizontal offset", 0, -60, 60 },
	{ "v4_ret_y", "Vertical offset", 0, -60, 60 },
	{ "v4_ret_pulse", "Pulse amount", 0, 0, 16 },
	{ "v4_ret_split", "Individual rainbow arms", 0, 0, 1 },
	{ "v4_finish", "First person finish", 0, 0, 11 },
	{ "v4_coat_rgb", "Base color", 7888383, 0, 16777215 },
	{ "v4_coat_alt", "Accent color", 4319962, 0, 16777215 },
	{ "v4_coat_cycle", "Rainbow finish", 0, 0, 1 },
	{ "v4_coat_luma", "Brightness", 100, 15, 180 },
	{ "v4_coat_speed", "Animation speed", 100, 10, 400 },
	{ "v4_coat_density", "Band density", 8, 1, 32 },
	{ "v4_wire", "Wireframe", 0, 0, 2 },
	{ "v4_wire_rgb", "Wire color", 6946803, 0, 16777215 },
	{ "v4_wire_cycle", "Rainbow wire", 0, 0, 1 },
	{ "v4_wire_alpha", "Wire opacity", 210, 10, 255 },
	{ "v4_wire_glow", "Additive edges", 0, 0, 1 },
	{ "v4_map_tint", "Color map geometry", 0, 0, 1 },
	{ "v4_map_rgb", "World color", 6329599, 0, 16777215 },
	{ "v4_map_cycle", "Rainbow world", 0, 0, 1 },
	{ "v4_map_strength", "Intensity", 28, 0, 90 },
	{ "v4_map_blend", "Blend", 0, 0, 2 },
	{ "v4_map_speed", "Cycle speed", 60, 5, 300 },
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

static struct {
	char command[32];
	int session, tenths, last, pending;
	double changed;
} speedLink;

static int V4_RemotePlay(void)
{
	return cls.state == ca_active && cls.signon == SIGNONS && !SV_Active() &&
		!cls.demoplayback && !cl.background && !cls.spectator;
}

int V4_PluginLinked(void)
{
	return speedLink.command[0] && speedLink.session==cl.servercount && V4_RemotePlay();
}

static void V4_RequestSpeed(int value)
{
	if (speedLink.tenths)
		CL_ServerCommand(true,"%s %d\n",speedLink.command,value);
	else
		CL_ServerCommand(true,"%s %d.%d\n",speedLink.command,value/10,value%10);
	Con_Printf("Requested %d.%dx from the server plugin.\n",value/10,value%10);
	speedLink.last=value;
}

static void V4_SpeedLink_f(void)
{
	const char *name=Cmd_Argv(1);
	if (Cmd_Argc()==2 && !Q_strcmp(name,"off")) {
		if (speedLink.command[0] && V4_RemotePlay() && cl.servercount==speedLink.session)
			V4_RequestSpeed(10);
		memset(&speedLink,0,sizeof(speedLink));
		Con_Printf("Speed link off.\n");
		return;
	}
	if (Cmd_Argc()<2 || Cmd_Argc()>3 || !*name || Q_strlen(name)>=sizeof(speedLink.command) ||
		(Cmd_Argc()==3 && Q_strcmp(Cmd_Argv(2),"tenths"))) {
		Con_Printf("Usage: v4_speed_link <plugin_command> [tenths] or v4_speed_link off\n");
		return;
	}
	for (const char *p=name; *p; ++p)
		if (!((*p>='A' && *p<='Z') || (*p>='a' && *p<='z') ||
			(*p>='0' && *p<='9') || *p=='_')) {
			Con_Printf("Use a plugin command containing letters, numbers or underscores.\n");
			return;
		}
	if (!V4_RemotePlay()) {
		Con_Printf("Join your plugin server as a player first.\n");
		return;
	}
	memset(&speedLink,0,sizeof(speedLink));
	Q_strncpy(speedLink.command,name,sizeof(speedLink.command));
	speedLink.tenths=Cmd_Argc()==3;
	speedLink.session=cl.servercount;
	Con_Printf("Speed link enabled for this map. Server approval required.\n");
}

static void V4_UpdateSpeedLink(void)
{
	if (!speedLink.command[0]) return;
	if (!V4_RemotePlay() || cl.servercount!=speedLink.session) {
		memset(&speedLink,0,sizeof(speedLink));
		return;
	}
	float raw=Cvar_VariableValue("v4_online_rate");
	if (!(raw>=10 && raw<=100)) return;
	int value=(int)(raw+0.5f);
	double now=Platform_DoubleTime();
	if (value!=speedLink.pending) {
		speedLink.pending=value;
		speedLink.changed=now;
	}
	if (value!=speedLink.last && now-speedLink.changed>=0.35)
		V4_RequestSpeed(value);
}

void V4_GraphicsInit( void )
{
	Cmd_AddRestrictedCommand("v4_speed_link",V4_SpeedLink_f,"Connect online speed slider to a server plugin");
	for( size_t i = 0; i < ARRAYSIZE( v4_settings ); ++i )
	{
		char value[32];
		Q_snprintf( value, sizeof( value ), "%d", v4_settings[i].def );
		Cvar_Get( v4_settings[i].name, value, FCVAR_ARCHIVE, v4_settings[i].description );
	}
	Cvar_Get("wm_left","-1",FCVAR_ARCHIVE,"Watermark horizontal anchor");
 Cvar_Get("wm_top","-1",FCVAR_ARCHIVE,"Watermark vertical anchor");
 Cvar_Get( "v4_local_models", "0", FCVAR_READ_ONLY, "client-side model cosmetics available" );
	Cvar_Get( "v4_local_preview", "0", FCVAR_READ_ONLY, "internal local display preview state" );
#if XASH_ANDROID && XASH_SDL
	Cmd_AddRestrictedCommand( "customizations", V4_OpenCustomizations_f, "open display settings" );
#endif
}

void V4_GraphicsShutdown( void )
{
	Cmd_RemoveCommand("v4_speed_link");
	memset(&speedLink,0,sizeof(speedLink));
#if XASH_ANDROID && XASH_SDL
	Cmd_RemoveCommand( "customizations" );
#endif
}

void V4_GraphicsUpdate( void )
{
	V4_UpdateSpeedLink();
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
	char data[4096], *s = data, *end;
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
		!(Cvar_VariableValue("z0h1xx3d_fov_circle") && Cvar_VariableValue("z0h1xx3d_aimbot")) )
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
		float len=V4_Value("v4_cross_length",1,30)*scale;
		float gap=V4_Value("v4_cross_gap",0,20)*scale;
		float t=V4_Value("v4_cross_width",1,8)*scale;
		int alpha=(int)V4_Value("v4_cross_alpha",20,255);
#define RET(k) Cvar_VariableValue("v4_ret_" k)
		int shape=RET("shape"),split=RET("split"),cycle=V4_Value("v4_cross_cycle",0,1);
		float angle=fmod(RET("angle")+host.realtime*RET("spin"),360)*M_PI/180;
		float pulse=scale*RET("pulse")*(.5f+.5f*sinf(host.realtime*4));
		float radius=scale*RET("radius")+pulse,dot=scale*RET("dot"),edge=scale*RET("edge");
		gap+=pulse;x+=scale*RET("x");y+=scale*RET("y");
		int n=shape==4||shape==5?36:shape==8?8:shape==9?3:shape==10?6:4;
		for(int pass=(int)V4_Value("v4_cross_outline",0,1);pass>=0;--pass){
			float pad=pass?edge:0;
			if(pass)V4_Color("v4_ret_edge_rgb",color,alpha);
			else if(cycle)V4_Rainbow(color,0,alpha);
			else V4_Color("v4_cross_rgb",color,alpha);
			ref.dllFuncs.GL_SetRenderMode(kRenderTransTexture);
			ref.dllFuncs.GL_Bind(XASH_TEXTURE0,R_GetBuiltinTexture(REF_WHITE_TEXTURE));
			ref.dllFuncs.Begin(TRI_QUADS);
			for(int i=0;i<n+(shape==5?4:0);i++){
				if(shape==11||(shape==1&&i==3)||(shape==3&&i>1))continue;
				if(split&&!pass)V4_Rainbow(color,i*6.2831853f/n,alpha);
				ref.dllFuncs.Color4ub(color[0],color[1],color[2],alpha);
				float a=angle+i*2*M_PI/n,b=a+2*M_PI/n;
				if(shape==2||shape==7){a+=M_PI/4;b+=M_PI/4;}
				if(shape==3)a=angle+M_PI*(.25f+i*.5f);
				if(shape==9)a-=M_PI*.5f;
				if(i>=n)a=angle+(i-n)*M_PI/2;
				float u=cosf(a),v=sinf(a),start=gap+(i>=n?radius:0);
				float ax=u*start,ay=v*start,bx=ax+len*u,by=ay+len*v;
				if(shape>=4&&shape<=7&&i<n){
					ax=u*radius;ay=v*radius;bx=radius*cosf(b);by=radius*sinf(b);
				}
				if(shape==12){ax=u*radius+v*len*.5f;ay=v*radius-u*len*.5f;bx=ax-v*len;by=ay+u*len;}
				if(shape==13){bx-=v*len*.65f;by+=u*len*.65f;}
				float dist=hypotf(bx-ax,by-ay);
				if(dist<.01f)continue;
				u=(bx-ax)/dist;v=(by-ay)/dist;
				float nx=-v*(t*.5f+pad),ny=u*(t*.5f+pad);
				ax+=x-u*pad;ay+=y-v*pad;bx+=x+u*pad;by+=y+v*pad;
				ref.dllFuncs.Vertex3f(ax+nx,ay+ny,0);ref.dllFuncs.Vertex3f(bx+nx,by+ny,0);
				ref.dllFuncs.Vertex3f(bx-nx,by-ny,0);ref.dllFuncs.Vertex3f(ax-nx,ay-ny,0);
			}
			ref.dllFuncs.End();
			ref.dllFuncs.GL_SetRenderMode(kRenderNormal);
			if(shape==11||V4_Value("v4_cross_dot",0,1))
				V4_Rect(x-dot*.5f-pad,y-dot*.5f-pad,dot+2*pad,dot+2*pad,color);
		}
#undef RET

	}
}

#include "indicator_font.inc"
static int V4_IndicatorTexture(void)
{
	static int texture;
	int w=0,h=0;
	if(texture>0){
		R_GetTextureParms(&w,&h,texture);
		if(w==512 && h==512)return texture;
	}
	byte *pixels=Mem_Calloc(cls.mempool,512*512*4);
	if(!pixels)return 0;
	int p=0;
	for(int i=0;i<ARRAYSIZE(hudRuns);i+=2)
		for(int j=0;j<hudRuns[i];j++){
			pixels[p++]=255;pixels[p++]=255;pixels[p++]=255;pixels[p++]=hudRuns[i+1];
		}
	texture=ref.dllFuncs.GL_CreateTexture("*v4_indicators",512,512,pixels,TF_NOMIPMAP|TF_CLAMP|TF_HAS_ALPHA);
	Mem_Free(pixels);
	return texture;
}

static struct {
 float x,y,w,h,dx,dy;
 double start,drawn;
 int finger;
 qboolean held,drag;
} wm;

int V4_WatermarkTouch(int type,int finger,float nx,float ny)
{
 double now=Platform_DoubleTime();
 float px=nx*refState.width,py=ny*refState.height;
 if(type==event_down){
  if(wm.held && wm.finger!=finger)return false;
  wm.held=false;
  if(cls.key_dest!=key_game||cls.state!=ca_active||wm.w<=0||now-wm.drawn>0.25||
   px<wm.x||py<wm.y||px>wm.x+wm.w||py>wm.y+wm.h)return false;
  wm.held=true;wm.drag=false;wm.finger=finger;wm.start=now;
  wm.dx=px-wm.x;wm.dy=py-wm.y;
  return true;
 }
 if(!wm.held||wm.finger!=finger)return false;
 if(type==event_up){
  if(wm.drag){
   Cvar_SetValue("wm_left",wm.x/Q_max(1.0f,refState.width-wm.w));
   Cvar_SetValue("wm_top",wm.y/Q_max(1.0f,refState.height-wm.h));
  }
  wm.held=wm.drag=false;
 }else if(now-wm.start>=0.32){
  wm.drag=true;
  wm.x=bound(0.0f,px-wm.dx,Q_max(0.0f,refState.width-wm.w));
  wm.y=bound(0.0f,py-wm.dy,Q_max(0.0f,refState.height-wm.h));
 }
 return true;
}

static double V4_MatchRate(double now, double timestamp, int session, int active)
{
	static int tracking, lastSession;
	static double start, initial, previous, rate;
	if (!active || !tracking || session != lastSession || timestamp < previous ||
		now < start || now - start > 3.0)
	{
		tracking = active;
		lastSession = session;
		start = now;
		initial = previous = timestamp;
		rate = -1;
	}
	else if (now - start >= 1.5)
	{
		rate = (timestamp - initial) / (now - start);
		start = now;
		initial = timestamp;
	}
	previous = timestamp;
	return rate;
}

void V4_DrawDiagnostics( void )
{
	static double stamp, sample, groundSince;
	static unsigned frames, count, head, airSamples, gains;
	static float fps, history[48], prevSpeed, contactMs;
	static qboolean previousGround, trainingActive;
	double now = Platform_DoubleTime();
	const double matchRate = V4_MatchRate(now, cl.mtime[0], cl.servercount,
		cls.state == ca_active && !cl.background && cls.signon == SIGNONS);
	if( cls.state != ca_active || cl.background || cls.signon != SIGNONS )
	{
		wm.w=0; wm.held=wm.drag=false;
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
	char lines[5][96]; int n = 0;
	if( V4_Value( "v4_fps", 0, 1 )) Q_snprintf( lines[n++], 96, fps > 0 ? "%.0f FPS" : "FPS --", fps );
	if( V4_Value( "v4_ping", 0, 1 ))
	{
		if( cls.demoplayback || cl.playernum < 0 || cl.playernum >= cl.maxclients || cl.playernum >= MAX_CLIENTS )
			Q_strncpy( lines[n++], "PING --", 96 );
		else Q_snprintf( lines[n++], 96, "%d ms", cl.players[cl.playernum].ping );
	}
	if( V4_Value( "v4_speed", 0, 1 ) && !cls.spectator )
		{
		if (matchRate >= 0)
			Q_snprintf(lines[n++], 96, "%.0f u/s   Match %.1fx", speed, matchRate);
		else
			Q_snprintf(lines[n++], 96, "%.0f u/s   Match --", speed);
	}
	if(n>1){
  for(int i=1;i<n;i++){
   Q_strncat(lines[0],"   ",96);
   Q_strncat(lines[0],lines[i],96);
  }
  n=1;
 }
 if( training )
 {
  Q_snprintf( lines[n++], 96, "Ground contact %.0f ms", contactMs );
		Q_snprintf( lines[n++], 96, "Air gain samples %u%%", airSamples ? (unsigned)(100.0 * gains / airSamples) : 0 );
	}
	if(!n){wm.w=0;wm.held=wm.drag=false;return;}
	int tex=V4_IndicatorTexture();
	if(tex<=0)return;
	float scale=V4_Value("v4_hud_scale",75,300)*bound(16.0f,refState.height/32.0f,42.0f)/4200.0f;
	int longest=1;
	for(int i=0;i<n;i++){
		int len=0;
		for(const char *p=lines[i];*p;p++)len+=hudAdvance[(unsigned char)*p];
		longest=Q_max(longest,len);
	}
	scale=Q_min(scale,(refState.width-48.0f)/(longest+4));
	scale=Q_min(scale,(refState.height-40.0f-(training?42:0))/(50*n));
	if(scale<=0)return;
	int w=(int)(longest*scale+1),h=(int)(50*scale+0.5f);
	if( training ) w = Q_max( w, 144 );
	w += 16;
	int total = n * h + 12 + (training ? 42 : 0);
	int pos = (int)V4_Value( "v4_hud_pos", 0, 3 );
	float x = Q_max( 4, pos & 1 ? refState.width - w - 12 : 12 );
	float y = Q_max( 4, pos & 2 ? refState.height - total - 12 : 12 );
	static int prevCorner=-1;
 if(prevCorner!=-1&&pos!=prevCorner){
  Cvar_SetValue("wm_left",-1);Cvar_SetValue("wm_top",-1);
  wm.held=wm.drag=false;
 }
 prevCorner=pos;
 float left=V4_Value("wm_left",-1,1),top=V4_Value("wm_top",-1,1);
 if(left>=0&&top>=0){x=left*(refState.width-w);y=top*(refState.height-total);}
 if(wm.drag){x=wm.x;y=wm.y;}
 wm.x=x=bound(0.0f,x,Q_max(0.0f,refState.width-w));
 wm.y=y=bound(0.0f,y,Q_max(0.0f,refState.height-total));
 wm.w=w;wm.h=total;wm.drawn=now;
 rgba_t fg, bg;
	V4_Color( "v4_hud_rgb", fg, 255 );
	MakeRGBA( bg, 14, 16, 22, 215 );
	V4_Rect( x, y, w, total, bg );
 rgba_t stripe; MakeRGBA(stripe,255,49,76,255);
 V4_Rect(x,y,wm.held?5:3,total,stripe);
	ref.dllFuncs.CullFace(TRI_NONE);
	ref.dllFuncs.GL_SetRenderMode(kRenderTransTexture);
	ref.dllFuncs.Color4ub(fg[0],fg[1],fg[2],255);
	for(int i=0;i<n;i++){
		float pen=x+8;
		for(const char *p=lines[i];*p;p++){
			int c=(unsigned char)*p;
			float u=c%8*64,v=(c/8-4)*48;
			if(c!=' ')ref.dllFuncs.R_DrawStretchPic(pen-3*scale,y+6+i*h,64*scale,48*scale,
				u/512,v/512,(u+64)/512,(v+48)/512,tex);
			pen+=hudAdvance[c]*scale;
		}
	}
	ref.dllFuncs.GL_SetRenderMode(kRenderNormal);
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
