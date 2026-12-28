// History uses the same render clock as CL_ComputePlayerOrigin.
// The trail never writes to interpolation settings, entities or commands.
enum { TRAIL_BONES = 17, TRAIL_CAP = 48 };
typedef struct {
	double time;
	unsigned valid;
	vec3_t point[TRAIL_BONES];
} trail_pose_t;
typedef struct {
	int count, next, userid, model, team;
	trail_pose_t poses[TRAIL_CAP];
} trail_track_t;
static trail_track_t trails[MAX_CLIENTS + 1];
static qboolean trail_active;

static void Trail_Reset( void )
{
	if( !trail_active ) return;
	for( int i=1; i<=MAX_CLIENTS; ++i ) trails[i].count = trails[i].next = 0;
	trail_active = false;
}

static trail_pose_t *Trail_At( trail_track_t *track, int age )
{
	return &track->poses[(track->next + TRAIL_CAP - age - 1) % TRAIL_CAP];
}

static qboolean Trail_Sample( trail_track_t *track, double time, trail_pose_t *pose )
{
	for( int i=1; i<track->count; ++i ) {
		const trail_pose_t *a = Trail_At(track,i), *b = Trail_At(track,i-1);
		if( time < a->time ) continue;
		if( time > b->time || b->time <= a->time ) return false;
		const float f = (float)((time - a->time)/(b->time - a->time));
		pose->valid = a->valid & b->valid;
		for( int j=0; j<TRAIL_BONES; ++j ) {
			if( !(pose->valid & (1u<<j)) ) continue;
			for( int k=0; k<3; ++k )
				pose->point[j][k] = a->point[j][k] + f*(b->point[j][k]-a->point[j][k]);
		}
		return true;
	}
	return false;
}

// Batch the limbs of a pose together. Their width scales with projected body size.
static void Trail_Paint( trail_pose_t *pose, int color, int alpha )
{
	static const int parent[TRAIL_BONES] = {-1,0,1,2,3,1,5,6,1,8,9,4,11,12,4,14,15};
	float x[TRAIL_BONES], y[TRAIL_BONES];
	unsigned projected = 0;
	for( int j=0; j<TRAIL_BONES; ++j ) {
		vec3_t ndc;
		if( !(pose->valid & (1u<<j)) || ref.dllFuncs.WorldToScreen(pose->point[j],ndc) ) continue;
		if( !(fabsf(ndc[0]) < 1.4f && fabsf(ndc[1]) < 1.4f) ) continue;
		x[j] = (1 + ndc[0]) * refState.width * 0.5f;
		y[j] = (1 - ndc[1]) * refState.height * 0.5f;
		projected |= 1u<<j;
	}
	if( (projected & 17u) != 17u ) return;
	const float scale = bound(0.85f, refState.height / 720.0f, 1.85f);
	const float radius = bound(1.7f*scale, fabsf(y[4]-y[0])*0.115f, 19.0f*scale);
	ref.dllFuncs.GL_SetRenderMode(kRenderTransTexture);
	ref.dllFuncs.GL_Bind(XASH_TEXTURE0,R_GetBuiltinTexture(REF_WHITE_TEXTURE));
	ref.dllFuncs.Begin(TRI_QUADS);
	ref.dllFuncs.Color4ub(ESP_RGB(color),alpha);
	for( int j=1; j<TRAIL_BONES; ++j ) {
		int p = parent[j];
		if( !(projected & (1u<<j)) || !(projected & (1u<<p)) ) continue;
		float dx=x[j]-x[p], dy=y[j]-y[p], length=sqrtf(dx*dx+dy*dy);
		if( length < 0.5f ) continue;
		const float half = Q_max(0.75f*scale,radius*(j==1 ? 0.65f : j<=4 ? 1.15f : 0.47f));
		float nx = -dy*half/length, ny = dx*half/length;
		ref.dllFuncs.Vertex3f(x[p]+nx,y[p]+ny,0);
		ref.dllFuncs.Vertex3f(x[j]+nx,y[j]+ny,0);
		ref.dllFuncs.Vertex3f(x[j]-nx,y[j]-ny,0);
		ref.dllFuncs.Vertex3f(x[p]-nx,y[p]-ny,0);
	}
	ref.dllFuncs.End();
	ref.dllFuncs.GL_SetRenderMode(kRenderNormal);
	Menu_Circle(x[0],y[0],radius,ESP_RGB(color),alpha);
}

static void Trail_Draw( const vec3_t eye )
{
	static int server, self;
	static double last;
	if( !z0h1xx3d_backtrack.value || !cl.validsequence || cl.intermission ) {
		Trail_Reset();
		return;
	}
	static float lastInterp;
	const float offset = cl_nointerp.value > 0 ? 0 : cl_interp.value;
	const double now = cl.time - offset;
	// A timing change shifts the render clock. Do not join two different timelines.
	if( offset != lastInterp ) Trail_Reset();
	lastInterp = offset;
	if( server != cl.servercount || self != cl.playernum || now < last || now-last > 0.2 )
		Trail_Reset();
	self = cl.playernum;
	server = cl.servercount;
	last = now;
	trail_active = true;
	const int count = bound(2,(int)z0h1xx3d_backtrack_poses.value,6);
	const double span = bound(100.0f,z0h1xx3d_backtrack_ms.value,500.0f) * 0.001;
	const int color = ESP_Packed(z0h1xx3d_esp_color_trail.value);
	const float range = z0h1xx3d_esp_max_distance.value;
	const float ox = menu.ox, oy = menu.oy, scale = menu.scale;
	menu.ox = menu.oy = 0;
	menu.scale = 1;
	for( int i=1; i<=MAX_CLIENTS; ++i ) {
		trail_track_t *track = &trails[i];
		int team=0, stats[11]={0};
		cl_entity_t *e = i<=cl.maxclients ? Cheat_VisualPlayer(i,stats,&team) : NULL;
		vec3_t delta;
		if( !e ) { track->count=0; continue; }
		VectorSubtract(e->origin,eye,delta);
		if( range>0 && VectorLength(delta)*0.0254f>range ) { track->count=0; continue; }
		trail_pose_t current = {0};
		current.time = now;
		for( int j=0; j<TRAIL_BONES; ++j )
			if( CL_GetStudioBonePosition(i,j,current.point[j]) ) current.valid |= 1u<<j;
		if( (current.valid & 17u) != 17u ) { track->count=0; continue; }
		if( track->count ) {
			const trail_pose_t *prev = Trail_At(track,0);
			VectorSubtract(current.point[4],prev->point[4],delta);
			if( track->team!=team || track->userid!=cl.players[i-1].userid ||
			    track->model!=e->curstate.modelindex || now-prev->time>0.2 || VectorLength(delta)>128 )
				track->count=0;
		}
		if( !track->count || now-Trail_At(track,0)->time >= 0.012 ) {
			track->userid=cl.players[i-1].userid;
			track->model=e->curstate.modelindex;
			track->team=team;
			track->poses[track->next]=current;
			track->next=(track->next+1)%TRAIL_CAP;
			if( track->count<TRAIL_CAP ) ++track->count;
		}
		for( int j=count; j>=1; --j ) {
			trail_pose_t past;
			if( !Trail_Sample(track,now-span*j/count,&past) ) continue;
			// Don't stack copies on a stationary player.
			VectorSubtract(past.point[4],current.point[4],delta);
			if( VectorLength(delta)<0.75f ) {
				VectorSubtract(past.point[0],current.point[0],delta);
				if( VectorLength(delta)<0.75f ) continue;
			}
			Trail_Paint(&past,color,26 + (count-j)*112/(count-1));
		}
	}
	menu.ox=ox; menu.oy=oy; menu.scale=scale;
}
