/* V4 client display and diagnostics. No gameplay commands or touch changes. */
#ifndef GRAPHICS_V4_H
#define GRAPHICS_V4_H
void V4_GraphicsInit( void );
void V4_GraphicsShutdown( void );
void V4_GraphicsUpdate( void );
void V4_DrawDisplayFilter( void );
int V4_WatermarkTouch(int type,int finger,float nx,float ny);
void V4_DrawDiagnostics( void );
void V4_Rainbow( rgba_t color, float phase, byte alpha );
#endif
