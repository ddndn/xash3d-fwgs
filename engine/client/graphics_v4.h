/* V4 display, touch and server plugin state. */
#ifndef GRAPHICS_V4_H
#define GRAPHICS_V4_H
int V4_PluginLinked(void);
void V4_GraphicsInit( void );
void V4_GraphicsShutdown( void );
void V4_GraphicsUpdate( void );
void V4_DrawDisplayFilter( void );
int V4_WatermarkTouch(int type,int finger,float nx,float ny);
void V4_DrawDiagnostics( void );
void V4_Rainbow( rgba_t color, float phase, byte alpha );
#endif
