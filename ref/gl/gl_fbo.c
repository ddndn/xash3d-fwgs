/*
gl_fbo.c - offscreen render targets
Copyright (C) 2026 Alibek Omarov

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.
*/

#include "gl_local.h"

#if !XASH_ANDROID && ( !XASH_GLES || !XASH_GL_STATIC )
static void GL_FreeRenderTarget( gl_rendertarget_t *target )
{
	if( target->fbo )
		pglDeleteFramebuffers( 1, &target->fbo );

	if( target->color )
		pglDeleteRenderbuffers( 1, &target->color );

	if( target->depth )
		pglDeleteRenderbuffers( 1, &target->depth );

	if( target->texnum )
		GL_FreeTexture( target->texnum );

	memset( target, 0, sizeof( *target ));
}

static GLuint GL_CreateRenderbuffer( GLenum format, int width, int height, int samples )
{
	GLuint rb;

	pglGenRenderbuffers( 1, &rb );
	pglBindRenderbuffer( GL_RENDERBUFFER, rb );

	if( samples )
		pglRenderbufferStorageMultisample( GL_RENDERBUFFER, samples, format, width, height );
	else
		pglRenderbufferStorage( GL_RENDERBUFFER, format, width, height );

	return rb;
}

static qboolean GL_CreateRenderTarget( gl_rendertarget_t *rt, const char *name, int width, int height, int samples, rt_flags_t flags )
{
	if( unlikely( samples && FBitSet( flags, RT_COLOR_TEXTURE )))
	{
		// MSAA doesn't need texture, so it's unused path
		gEngfuncs.Con_Printf( S_ERROR "%s: multisampled color textures are not supported yet (%s)\n", __func__, name );
		return false;
	}

	pglGenFramebuffers( 1, &rt->fbo );
	pglBindFramebuffer( GL_FRAMEBUFFER, rt->fbo );

	if( !FBitSet( flags, RT_COLOR_TEXTURE ))
	{
		rt->color = GL_CreateRenderbuffer( GL_RGBA8, width, height, samples );
		pglFramebufferRenderbuffer( GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, rt->color );
	}
	else
	{
		rt->texnum = GL_CreateTexture( name, width, height, NULL, TF_NOMIPMAP|TF_CLAMP|TF_HAS_ALPHA );
		if( !rt->texnum )
		{
			gEngfuncs.Con_Printf( S_ERROR "%s: can't create %dx%d color texture for %s\n", __func__, width, height, name );
			pglBindFramebuffer( GL_FRAMEBUFFER, 0 );
			GL_FreeRenderTarget( rt );
			return false;
		}

		gl_texture_t *tex = R_GetTexture( rt->texnum );

		if( tex->width != width || tex->height != height )
		{
			gEngfuncs.Con_Printf( S_ERROR "%s: for %s got %dx%d texture, expected %dx%d\n", __func__, name, tex->width, tex->height, width, height );
			pglBindFramebuffer( GL_FRAMEBUFFER, 0 );
			GL_FreeRenderTarget( rt );
			return false;
		}

		pglFramebufferTexture2D( GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex->texnum, 0 );
	}

	if( FBitSet( flags, RT_DEPTH ))
	{
		rt->depth = GL_CreateRenderbuffer( GL_DEPTH24_STENCIL8, width, height, samples );
		pglFramebufferRenderbuffer( GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, rt->depth );
		if( glState.stencilEnabled )
			pglFramebufferRenderbuffer( GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, rt->depth );
	}

	GLenum status = pglCheckFramebufferStatus( GL_FRAMEBUFFER );

	pglBindRenderbuffer( GL_RENDERBUFFER, 0 );
	pglBindFramebuffer( GL_FRAMEBUFFER, 0 );

	if( status != GL_FRAMEBUFFER_COMPLETE )
	{
		gEngfuncs.Con_Printf( S_ERROR "%s: %s is incomplete (0x%x)\n", __func__, name, status );
		GL_FreeRenderTarget( rt );
		return false;
	}

	rt->width = width;
	rt->height = height;
	rt->samples = samples;

	return true;
}

/*
================
GL_FreeRenderTargets

deletes all render targets, rendering goes directly to the window afterwards
================
*/
void GL_FreeRenderTargets( void )
{
	GL_FreeRenderTarget( &tr.targets.msaa );
	GL_FreeRenderTarget( &tr.targets.scene );
	GL_FreeRenderTarget( &tr.targets.screen );
	glState.sceneTargetDrawn = false;
}

static int GL_SceneTargetSamples( void )
{
	if( glConfig.max_multisamples <= 1 || !gl_msaa.value )
		return 0;

	if( !GL_Support( GL_FRAMEBUFFER_MULTISAMPLE_EXT ) || !GL_Support( GL_FRAMEBUFFER_BLIT_EXT ))
		return 0;

	GLint max_samples = 0;
	pglGetIntegerv( GL_MAX_SAMPLES, &max_samples );

	return Q_min( glConfig.max_multisamples, max_samples );
}

static void GL_GetWindowSize( int *width, int *height )
{
	if( tr.rotation & 1 )
	{
		*width = gpGlobals->height;
		*height = gpGlobals->width;
	}
	else
	{
		*width = gpGlobals->width;
		*height = gpGlobals->height;
	}
}

/*
================
GL_GetSceneTargetSize

size of the 3D scene surface in the same orientation as gpGlobals,
window size when render targets are inactive
================
*/
void GL_GetSceneTargetSize( int *width, int *height )
{
	if( !GL_RenderTargetsActive( ))
	{
		*width = gpGlobals->width;
		*height = gpGlobals->height;
	}
	else if( tr.rotation & 1 )
	{
		*width = tr.targets.scene.height;
		*height = tr.targets.scene.width;
	}
	else
	{
		*width = tr.targets.scene.width;
		*height = tr.targets.scene.height;
	}
}

/*
================
GL_CheckRenderTargets

called at frame start, creates, resizes or frees render targets
to match r_scene_scale and MSAA settings, binds the screen target
================
*/
static void GL_UpdateRenderTargets( int size )
{
	int width, height;
	float scale = bound( 0.1f, r_scene_scale.value, 8.0f );
	qboolean wanted = scale != 1.0f;

	GL_GetWindowSize( &width, &height );
	static int lastSize = -1;
	if( size != lastSize ) {
		tr.targets.failed = false;
		lastSize = size;
	}
	int scene_width = Q_max( 1, Q_rint( width * scale ));
	int scene_height = Q_max( 1, Q_rint( height * scale ));
	// 0 retains the engine's original scale. 1 explicitly selects native.
	if( size != 0 ) {
		int w = size >> 12, h = size & 4095;
		if( size == 1 || ( w == gpGlobals->width && h == gpGlobals->height ) ) {
			wanted = false;
		} else if( w < 320 || h < 200 || w*h > 3840*2160 ||
			w > glConfig.max_2d_texture_size || h > glConfig.max_2d_texture_size ) {
			wanted = false;
			tr.targets.failed = true;
		} else {
			scene_width = (tr.rotation&1) ? h : w;
			scene_height = (tr.rotation&1) ? w : h;
			wanted = true;
		}
	}

	if( FBitSet( r_scene_scale.flags, FCVAR_CHANGED ))
	{
		ClearBits( r_scene_scale.flags, FCVAR_CHANGED );
		tr.targets.failed = false;

		if( wanted && !GL_Support( GL_FRAMEBUFFER_OBJECT_EXT ))
			gEngfuncs.Con_Printf( S_WARN "r_scene_scale requires framebuffer objects, which are not supported\n" );
	}

	if( !wanted || !GL_Support( GL_FRAMEBUFFER_OBJECT_EXT ))
	{
		GL_FreeRenderTargets();
		return;
	}

	int samples = GL_SceneTargetSamples();

	if( GL_RenderTargetsActive( ) && tr.targets.scene.width == scene_width && tr.targets.scene.height == scene_height
		&& tr.targets.screen.width == width && tr.targets.screen.height == height
		&& tr.targets.msaa.samples == samples )
	{
		pglBindFramebuffer( GL_FRAMEBUFFER, tr.targets.screen.fbo );
		glState.sceneTargetDrawn = false;
		return;
	}

	GL_FreeRenderTargets();

	if( tr.targets.failed )
		return;

	if( samples && !GL_CreateRenderTarget( &tr.targets.msaa, "*fbo_msaa", scene_width, scene_height, samples, RT_DEPTH ))
	{
		gEngfuncs.Con_Printf( S_WARN "r_scene_scale: can't create %dx multisampled render target, continuing without\n", samples );
		samples = 0;
	}

	rt_flags_t scene_flags = RT_COLOR_TEXTURE;

	if( !samples )
		SetBits( scene_flags, RT_DEPTH );

	if( !GL_CreateRenderTarget( &tr.targets.scene, "*fbo_scene", scene_width, scene_height, 0, scene_flags )
		|| !GL_CreateRenderTarget( &tr.targets.screen, "*fbo_screen", width, height, 0, RT_COLOR_TEXTURE|RT_DEPTH ))
	{
		GL_FreeRenderTargets();
		tr.targets.failed = true;
		gEngfuncs.Con_Printf( S_ERROR "r_scene_scale: can't create render targets, rendering directly to the window\n" );
		return;
	}

	gEngfuncs.Con_Reportf( "%s: scene %dx%d (%dx MSAA), screen %dx%d\n", __func__, scene_width, scene_height, samples, width, height );

	pglBindFramebuffer( GL_FRAMEBUFFER, tr.targets.screen.fbo );
}

void GL_CheckRenderTargets( void )
{
	const float raw = gEngfuncs.pfnGetCvarFloat("z0h1xx3d_scene_size");
	const int size = raw>=0 && raw<=16777215 ? (int)raw : 0;
	GL_UpdateRenderTargets(size);
	// Report what was actually allocated. Leave the HUD and touch space native.
	int w,h;
	GL_GetSceneTargetSize(&w,&h);
	int live = 1;
	if( !GL_Support(GL_FRAMEBUFFER_OBJECT_EXT) ) live = -1;
	else if( size>1 && (w!=(size>>12) || h!=(size&4095)) ) live = -2;
	else if( (w!=gpGlobals->width || h!=gpGlobals->height) && w<4096 && h<4096 ) live = w*4096+h;
	if( gEngfuncs.pfnGetCvarPointer("z0h1xx3d_scene_live") && gEngfuncs.pfnGetCvarFloat("z0h1xx3d_scene_live")!=live )
		gEngfuncs.Cvar_SetValue("z0h1xx3d_scene_live",live);
}

static void GL_DrawTargetQuad( const gl_rendertarget_t *rt, int x, int y, int width, int height, GLint filter )
{
	matrix4x4 m;

	if( !rt->texnum )
	{
		gEngfuncs.Con_Printf( S_ERROR "%s: render target has no color texture\n", __func__ );
		return;
	}

	pglViewport( x, y, width, height );
	Matrix4x4_CreateOrtho( m, 0, width, height, 0, -99999, 99999 );
	pglMatrixMode( GL_PROJECTION );
	GL_LoadMatrix( m );

	Matrix4x4_LoadIdentity( m );
	pglMatrixMode( GL_MODELVIEW );
	GL_LoadMatrix( m );

	GL_Cull( GL_NONE );
	pglDisable( GL_DEPTH_TEST );
	pglDepthMask( GL_FALSE );
	pglDisable( GL_BLEND );
	pglDisable( GL_ALPHA_TEST );
	pglDisable( GL_FOG );
	pglColor4f( 1.0f, 1.0f, 1.0f, 1.0f );

	GL_Bind( XASH_TEXTURE0, rt->texnum );
	pglTexParameteri( GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter );
	pglTexParameteri( GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter );
	pglTexEnvi( GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_REPLACE );

	pglBegin( GL_QUADS );
		pglTexCoord2f( 0.0f, 1.0f );
		pglVertex2f( 0.0f, 0.0f );
		pglTexCoord2f( 1.0f, 1.0f );
		pglVertex2f( width, 0.0f );
		pglTexCoord2f( 1.0f, 0.0f );
		pglVertex2f( width, height );
		pglTexCoord2f( 0.0f, 0.0f );
		pglVertex2f( 0.0f, height );
	pglEnd();

	pglTexEnvi( GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE );
}

static void GL_BlitTarget( const gl_rendertarget_t *src, GLuint dst_fbo, int dst_x, int dst_y, int dst_width, int dst_height, GLenum filter )
{
	pglBindFramebuffer( GL_READ_FRAMEBUFFER, src->fbo );
	pglBindFramebuffer( GL_DRAW_FRAMEBUFFER, dst_fbo );
	pglBlitFramebuffer( 0, 0, src->width, src->height, dst_x, dst_y, dst_x + dst_width, dst_y + dst_height, GL_COLOR_BUFFER_BIT, filter );
}

/*
================
GL_BindSceneTarget

binds the surface 3D passes draw into
================
*/
void GL_BindSceneTarget( void )
{
	if( !GL_RenderTargetsActive( ))
		return;

	if( tr.targets.msaa.fbo )
		pglBindFramebuffer( GL_FRAMEBUFFER, tr.targets.msaa.fbo );
	else
		pglBindFramebuffer( GL_FRAMEBUFFER, tr.targets.scene.fbo );

	glState.sceneTargetDrawn = true;
}

/*
================
GL_BindWindowTarget

binds the window framebuffer for passes that read back their result, like cubemap shots
================
*/
void GL_BindWindowTarget( void )
{
	if( !GL_RenderTargetsActive( ))
		return;

	pglBindFramebuffer( GL_FRAMEBUFFER, 0 );
}

/*
================
GL_BindScreenTarget

resolves and upscales the scene into the screen target if it was drawn this frame,
then binds the screen target for 2D drawing
================
*/
void GL_BindScreenTarget( void )
{
	const gl_rendertarget_t *screen = &tr.targets.screen;

	if( !GL_RenderTargetsActive( ))
		return;

	if( glState.sceneTargetDrawn )
	{
		GLint filter = gl_fbo_nearest.value ? GL_NEAREST : GL_LINEAR;

		if( tr.targets.msaa.fbo )
			GL_BlitTarget( &tr.targets.msaa, tr.targets.scene.fbo, 0, 0, tr.targets.scene.width, tr.targets.scene.height, GL_NEAREST );

		if( GL_Support( GL_FRAMEBUFFER_BLIT_EXT ))
		{
			GL_BlitTarget( &tr.targets.scene, screen->fbo, 0, 0, screen->width, screen->height, filter );
		}
		else
		{
			pglBindFramebuffer( GL_FRAMEBUFFER, screen->fbo );
			GL_DrawTargetQuad( &tr.targets.scene, 0, 0, screen->width, screen->height, filter );
		}

		glState.sceneTargetDrawn = false;
	}

	pglBindFramebuffer( GL_FRAMEBUFFER, screen->fbo );
}

/*
================
GL_PresentScreenTarget

copies the screen target into the window before the buffer swap
================
*/
void GL_PresentScreenTarget( void )
{
	const gl_rendertarget_t *screen = &tr.targets.screen;

	if( !GL_RenderTargetsActive( ))
		return;

	if( GL_Support( GL_FRAMEBUFFER_BLIT_EXT ))
	{
		GL_BlitTarget( screen, 0, tr.offset_x, tr.offset_y, screen->width, screen->height, GL_NEAREST );
		pglBindFramebuffer( GL_FRAMEBUFFER, 0 );
	}
	else
	{
		pglBindFramebuffer( GL_FRAMEBUFFER, 0 );
		GL_DrawTargetQuad( screen, tr.offset_x, tr.offset_y, screen->width, screen->height, GL_NEAREST );
	}
}

#elif XASH_ANDROID
/*
 * Android keeps its native window for SDL, the HUD and input. A single
 * color texture and depth buffer are enough for the world. On an older
 * context without render targets the smaller viewport can still be copied.
 */
typedef struct
{
	void (APIENTRY *GenFramebuffers)( GLsizei, GLuint * );
	void (APIENTRY *DeleteFramebuffers)( GLsizei, const GLuint * );
	void (APIENTRY *BindFramebuffer)( GLenum, GLuint );
	void (APIENTRY *GenRenderbuffers)( GLsizei, GLuint * );
	void (APIENTRY *DeleteRenderbuffers)( GLsizei, const GLuint * );
	void (APIENTRY *BindRenderbuffer)( GLenum, GLuint );
	void (APIENTRY *RenderbufferStorage)( GLenum, GLenum, GLsizei, GLsizei );
	void (APIENTRY *FramebufferRenderbuffer)( GLenum, GLenum, GLenum, GLuint );
	void (APIENTRY *FramebufferTexture2D)( GLenum, GLenum, GLenum, GLuint, GLint );
	GLenum (APIENTRY *CheckFramebufferStatus)( GLenum );
} scene_api_t;

static scene_api_t sceneAPI;
static qboolean sceneBound, savedStencil;
static GLint windowFbo;

static qboolean GL_LoadSceneAPI( void )
{
#if XASH_GL4ES
	// Use the wrapper's objects and bindings, not the underlying EGL names.
#define SCENE_PROC( fn ) sceneAPI.fn = pgl##fn
#else
	if( !gEngfuncs.GL_GetProcAddress )
		return false;
#if XASH_NANOGL
#define SCENE_SUFFIX "OES"
	// The wrapper can advertise desktop extensions instead of the GLES
	// driver's actual extension list. Query the active SDL context as well.
	const char *extensions = glConfig.extensions_string;
	if( !extensions || !strstr( extensions, "GL_OES_framebuffer_object" ))
	{
		const GLubyte *(APIENTRY *getString)( GLenum ) = gEngfuncs.GL_GetProcAddress( "glGetString" );
		extensions = getString ? (const char *)getString( GL_EXTENSIONS ) : NULL;
		if( !extensions || !strstr( extensions, "GL_OES_framebuffer_object" ))
			return false;
	}
#else
#define SCENE_SUFFIX ""
#endif
#define SCENE_PROC( fn ) do { sceneAPI.fn = gEngfuncs.GL_GetProcAddress( "gl" #fn SCENE_SUFFIX ); if( !sceneAPI.fn ) return false; } while( 0 )
#endif
	SCENE_PROC( GenFramebuffers );
	SCENE_PROC( DeleteFramebuffers );
	SCENE_PROC( BindFramebuffer );
	SCENE_PROC( GenRenderbuffers );
	SCENE_PROC( DeleteRenderbuffers );
	SCENE_PROC( BindRenderbuffer );
	SCENE_PROC( RenderbufferStorage );
	SCENE_PROC( FramebufferRenderbuffer );
	SCENE_PROC( FramebufferTexture2D );
	SCENE_PROC( CheckFramebufferStatus );
#undef SCENE_PROC
#undef SCENE_SUFFIX
	return true;
}

static void GL_GetWindowSize( int *width, int *height )
{
	*width = ( tr.rotation & 1 ) ? gpGlobals->height : gpGlobals->width;
	*height = ( tr.rotation & 1 ) ? gpGlobals->width : gpGlobals->height;
}

static void GL_ReportSceneSize( int live )
{
	if( gEngfuncs.pfnGetCvarPointer( "z0h1xx3d_scene_live" ) &&
		gEngfuncs.pfnGetCvarFloat( "z0h1xx3d_scene_live" ) != live )
		gEngfuncs.Cvar_SetValue( "z0h1xx3d_scene_live", live );
}

static void GL_RestoreWindow( void )
{
	if( !sceneBound ) return;
	pglFlush();
	sceneAPI.BindFramebuffer( GL_FRAMEBUFFER, windowFbo );
	glState.stencilEnabled = savedStencil;
	sceneBound = false;
}

static void GL_FreeSceneBuffers( gl_rendertarget_t *scene )
{
	GL_RestoreWindow();
	if( scene->fbo ) sceneAPI.DeleteFramebuffers( 1, &scene->fbo );
	if( scene->depth ) sceneAPI.DeleteRenderbuffers( 1, &scene->depth );
	scene->fbo = scene->depth = 0;
}

void GL_FreeRenderTargets( void )
{
	gl_rendertarget_t *scene = &tr.targets.scene;
	GL_FreeSceneBuffers( scene );
	if( scene->texnum ) GL_FreeTexture( scene->texnum );
	memset( scene, 0, sizeof( *scene ));
	glState.sceneTargetDrawn = false;
}

void GL_GetSceneTargetSize( int *width, int *height )
{
	const gl_rendertarget_t *scene = &tr.targets.scene;
	*width = scene->texnum ? (( tr.rotation & 1 ) ? scene->height : scene->width ) : gpGlobals->width;
	*height = scene->texnum ? (( tr.rotation & 1 ) ? scene->width : scene->height ) : gpGlobals->height;
}

static int GL_SceneTextureExtent( int size )
{
	if( GL_Support( GL_ARB_TEXTURE_NPOT_EXT )) return size;
	int extent = 1;
	while( extent < size ) extent <<= 1;
	return extent;
}

static void GL_ClearSceneErrors( void )
{
	for( int i = 0; i < 16 && pglGetError() != GL_NO_ERROR; i++ ) {}
}

static qboolean GL_AttachScene( gl_rendertarget_t *scene, int w, int h, qboolean stencil )
{
	GLint previous = 0, rb = 0;
	pglFlush();
	GL_ClearSceneErrors();
	pglGetIntegerv( GL_FRAMEBUFFER_BINDING, &previous );
	pglGetIntegerv( GL_RENDERBUFFER_BINDING, &rb );
	if( pglGetError() != GL_NO_ERROR ) return false;
	sceneAPI.GenFramebuffers( 1, &scene->fbo );
	sceneAPI.GenRenderbuffers( 1, &scene->depth );
	if( !scene->fbo || !scene->depth )
	{
		GL_FreeSceneBuffers( scene );
		return false;
	}
	sceneAPI.BindFramebuffer( GL_FRAMEBUFFER, scene->fbo );
	sceneAPI.FramebufferTexture2D( GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0,
		GL_TEXTURE_2D, R_GetTexture( scene->texnum )->texnum, 0 );
	sceneAPI.BindRenderbuffer( GL_RENDERBUFFER, scene->depth );
	sceneAPI.RenderbufferStorage( GL_RENDERBUFFER, stencil ? GL_DEPTH24_STENCIL8 : GL_DEPTH_COMPONENT16, w, h );
	sceneAPI.FramebufferRenderbuffer( GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, scene->depth );
	if( stencil )
		sceneAPI.FramebufferRenderbuffer( GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, scene->depth );
	GLenum status = sceneAPI.CheckFramebufferStatus( GL_FRAMEBUFFER );
	sceneAPI.BindRenderbuffer( GL_RENDERBUFFER, rb );
	sceneAPI.BindFramebuffer( GL_FRAMEBUFFER, previous );
	if( pglGetError() != GL_NO_ERROR || status != GL_FRAMEBUFFER_COMPLETE )
	{
		GL_FreeSceneBuffers( scene );
		return false;
	}
	return true;
}

static qboolean sceneStencil;
static qboolean GL_CreateScene( int w, int h, qboolean tryFbo, qboolean canCopy )
{
	gl_rendertarget_t *scene = &tr.targets.scene;
	int tw = GL_SceneTextureExtent( w ), th = GL_SceneTextureExtent( h );
	if( tw > glConfig.max_2d_texture_size || th > glConfig.max_2d_texture_size )
		return false;
	GL_SelectTexture( XASH_TEXTURE0 );
	GL_ClearSceneErrors();
	scene->texnum = GL_CreateTexture( "*android_scene", tw, th, NULL, TF_NOMIPMAP|TF_CLAMP|TF_HAS_ALPHA );
	if( !scene->texnum ) return false;
	gl_texture_t *tex = R_GetTexture( scene->texnum );
	GL_Bind( XASH_TEXTURE0, scene->texnum );
	if( tex->width != tw || tex->height != th )
	{
		GL_FreeRenderTargets();
		return false;
	}
	scene->width = w;
	scene->height = h;
	sceneStencil = false;
	if( tryFbo )
	{
		// GL_CreateTexture may choose a sized format that an older GLES
		// wrapper cannot allocate. Retry with the ES base format when needed.
		if( pglGetError() != GL_NO_ERROR )
		{
			GL_ClearSceneErrors();
			pglTexImage2D( GL_TEXTURE_2D, 0, GL_RGBA, tw, th, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL );
		}
		if( glState.stencilEnabled && GL_AttachScene( scene, tw, th, true ))
		{
			sceneStencil = true;
			return true;
		}
		if( GL_AttachScene( scene, tw, th, false )) return true;
	}
	if( canCopy )
	{
		// The window may lack alpha. Use an RGB copy texture in that case.
		GL_ClearSceneErrors();
		pglTexImage2D( GL_TEXTURE_2D, 0, GL_RGB, tw, th, 0, GL_RGB, GL_UNSIGNED_BYTE, NULL );
		if( pglGetError() == GL_NO_ERROR )
		{
			tex->format = GL_RGB;
			return true;
		}
	}
	GL_FreeRenderTargets();
	return false;
}

void GL_CheckRenderTargets( void )
{
	static int lastW, lastH, lastWindowW, lastWindowH;
	const float raw = gEngfuncs.pfnGetCvarFloat( "z0h1xx3d_scene_size" );
	const int size = raw >= 0 && raw <= 16777215 ? (int)raw : 0;
	int width, height, w, h;
	GL_RestoreWindow();
	glState.sceneTargetDrawn = false;
	GL_GetWindowSize( &width, &height );
	if( width <= 0 || height <= 0 ) return;
	float scale = size ? 1.0f : bound( 0.1f, r_scene_scale.value, 8.0f );
	ClearBits( r_scene_scale.flags, FCVAR_CHANGED );
	w = size > 1 ? (( tr.rotation & 1 ) ? size & 4095 : size >> 12 ) : Q_rint( width * scale );
	h = size > 1 ? (( tr.rotation & 1 ) ? size >> 12 : size & 4095 ) : Q_rint( height * scale );
	if( (w == width && h == height) || w <= 0 || h <= 0 )
	{
		if( tr.targets.scene.texnum ) GL_FreeRenderTargets();
		lastW = 0;
		tr.targets.failed = false;
		GL_ReportSceneSize( 1 );
		return;
	}
	if( lastW != w || lastH != h || lastWindowW != width || lastWindowH != height ||
		( !tr.targets.scene.texnum && !tr.targets.failed ))
	{
		GL_FreeRenderTargets();
		lastW = w; lastH = h; lastWindowW = width; lastWindowH = height;
		const qboolean hasFbo = GL_LoadSceneAPI();
		// Try the exact request first, including supersampling. If memory or
		// old hardware prevents it, keep the requested aspect and scale down.
		float factor = 1.0f;
		int maxSize = Q_min( 4095, glConfig.max_2d_texture_size );
		if( w > maxSize ) factor = Q_min( factor, (float)maxSize / w );
		if( h > maxSize ) factor = Q_min( factor, (float)maxSize / h );
		if( !hasFbo )
		{
			factor = Q_min( factor, (float)width / w );
			factor = Q_min( factor, (float)height / h );
		}
		tr.targets.failed = true;
		for( int pass = 0; pass < 6; pass++ )
		{
			int sw = Q_max( 1, Q_rint( w * factor ));
			int sh = Q_max( 1, Q_rint( h * factor ));
			if( GL_CreateScene( sw, sh, hasFbo, sw <= width && sh <= height ))
			{
				tr.targets.failed = false;
				break;
			}
			factor = Q_min( factor * 0.75f, Q_min( (float)width / w, (float)height / h ));
		}
	}
	if( !tr.targets.scene.texnum )
	{
		GL_ReportSceneSize( -2 );
		return;
	}
	GL_GetSceneTargetSize( &w, &h );
	GL_ReportSceneSize( w * 4096 + h );
}

void GL_BindSceneTarget( void )
{
	gl_rendertarget_t *scene = &tr.targets.scene;
	if( scene->fbo && !sceneBound )
	{
		pglFlush();
		pglGetIntegerv( GL_FRAMEBUFFER_BINDING, &windowFbo );
		sceneAPI.BindFramebuffer( GL_FRAMEBUFFER, scene->fbo );
		savedStencil = glState.stencilEnabled;
		glState.stencilEnabled = sceneStencil;
		sceneBound = true;
	}
	glState.sceneTargetDrawn = scene->texnum != 0;
}

void GL_BindWindowTarget( void )
{
	GL_RestoreWindow();
	glState.sceneTargetDrawn = false;
}

void GL_BindScreenTarget( void )
{
	const gl_rendertarget_t *scene = &tr.targets.scene;
	if( !scene->texnum || !glState.sceneTargetDrawn ) return;
	glState.sceneTargetDrawn = false;
	GL_RestoreWindow();
	GL_CleanupAllTextureUnits();
	GL_Bind( XASH_TEXTURE0, scene->texnum );
	if( !scene->fbo )
	{
		GL_ClearSceneErrors();
		pglCopyTexSubImage2D( GL_TEXTURE_2D, 0, 0, 0, tr.offset_x, tr.offset_y,
			scene->width, scene->height );
		if( pglGetError() != GL_NO_ERROR )
		{
			GL_FreeRenderTargets();
			tr.targets.failed = true;
			GL_ReportSceneSize( -2 );
			return;
		}
	}

	int w, h;
	matrix4x4 m;
	GL_GetWindowSize( &w, &h );
	pglViewport( tr.offset_x, tr.offset_y, w, h );
	Matrix4x4_CreateOrtho( m, 0, w, h, 0, -99999, 99999 );
	pglMatrixMode( GL_PROJECTION );
	GL_LoadMatrix( m );
	Matrix4x4_LoadIdentity( m );
	pglMatrixMode( GL_MODELVIEW );
	GL_LoadMatrix( m );

	GL_Cull( GL_NONE );
	pglDisable( GL_DEPTH_TEST );
	pglDepthMask( GL_FALSE );
	pglDisable( GL_BLEND );
	pglDisable( GL_ALPHA_TEST );
	pglDisable( GL_FOG );
	pglColor4f( 1.0f, 1.0f, 1.0f, 1.0f );

	GLint filter = gl_fbo_nearest.value ? GL_NEAREST : GL_LINEAR;
	pglTexParameteri( GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter );
	pglTexParameteri( GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter );
	pglTexEnvi( GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_REPLACE );

	const gl_texture_t *tex = R_GetTexture( scene->texnum );
	// Sample pixel centers to avoid reading the unused POT padding along an edge.
	const float s0 = 0.5f / tex->width;
	const float t0 = 0.5f / tex->height;
	const float s1 = ( scene->width - 0.5f ) / tex->width;
	const float t1 = ( scene->height - 0.5f ) / tex->height;

	pglBegin( GL_QUADS );
		pglTexCoord2f( s0, t1 ); pglVertex2f( 0, 0 );
		pglTexCoord2f( s1, t1 ); pglVertex2f( w, 0 );
		pglTexCoord2f( s1, t0 ); pglVertex2f( w, h );
		pglTexCoord2f( s0, t0 ); pglVertex2f( 0, h );
	pglEnd();
	pglTexEnvi( GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE );
	// R_Set2DMode now sets up its usual native-sized projection and viewport.
}

void GL_PresentScreenTarget( void )
{
	GL_RestoreWindow();
}

#endif // !XASH_GLES || !XASH_GL_STATIC || XASH_ANDROID
