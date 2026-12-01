package com.akbar.ps5launcher;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.SoundPool;
import android.media.MediaPlayer;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    LauncherView launcher;
    SoundPool sounds;
    MediaPlayer startup, homeMusic;
    final Map<String,MediaPlayer> sfxPlayers = new HashMap<>();
    FrameLayout frame;
    VideoView introVideo, backgroundVideo;
    final Map<String,Integer> sfx = new HashMap<>();
    AudioManager audioManager;
    AudioFocusRequest audioFocusRequest;
    boolean audioFocusHeld=false, screenOff=false, wakeIntroPending=false, resumed=false, introRequested=false, introAudioStarted=false;
    BroadcastReceiver powerReceiver;
    static class UserProfile { String name, image; UserProfile(String n,String i){name=n;image=i;} }
    final ArrayList<UserProfile> profiles=new ArrayList<>(); int activeProfile=0;
    void loadProfiles(){profiles.clear();try{JSONArray a=new JSONArray(getPreferences(0).getString("profiles_data","[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);profiles.add(new UserProfile(o.optString("name","User"),o.optString("image","")));}}catch(Exception ignored){}if(profiles.isEmpty())profiles.add(new UserProfile(getPreferences(0).getString("profile","akbar"),""));activeProfile=Math.max(0,Math.min(getPreferences(0).getInt("active_profile",0),profiles.size()-1));getPreferences(0).edit().putString("profile",profiles.get(activeProfile).name).apply();}
    void saveProfiles(){try{JSONArray a=new JSONArray();for(UserProfile u:profiles){JSONObject o=new JSONObject();o.put("name",u.name);o.put("image",u.image);a.put(o);}getPreferences(0).edit().putString("profiles_data",a.toString()).putInt("active_profile",activeProfile).putString("profile",profiles.get(activeProfile).name).apply();}catch(Exception ignored){}}
    UserProfile currentProfile(){return profiles.get(Math.max(0,Math.min(activeProfile,profiles.size()-1)));}
    void chooseProfileImage(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,45);}

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) { getWindow().setStatusBarContrastEnforced(false); getWindow().setNavigationBarContrastEnforced(false); }
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        audioManager=(AudioManager)getSystemService(AUDIO_SERVICE);
        loadProfiles();
        loadSounds();
        startup=MediaPlayer.create(this,R.raw.startup);
        if(startup==null){Log.e("PS5Launcher","startup.mp3 gagal dimuat");}else{startup.setOnErrorListener((mp,what,extra)->{Log.e("PS5Launcher","startup.mp3 gagal diputar: "+what+"/"+extra);return true;});startup.setOnCompletionListener(mp->Log.d("PS5Launcher","startup.mp3 selesai"));}
        frame=new FrameLayout(this);
        backgroundVideo=new VideoView(this); frame.addView(backgroundVideo,new FrameLayout.LayoutParams(-1,-1));
        launcher=new LauncherView(this); launcher.page=0; launcher.setVisibility(View.INVISIBLE); frame.addView(launcher,new FrameLayout.LayoutParams(-1,-1));
        introVideo=new VideoView(this); frame.addView(introVideo,new FrameLayout.LayoutParams(-1,-1));
        setContentView(frame); setupBackgroundVideo();
        introVideo.setOnPreparedListener(mp->{fitVideo(introVideo,mp);mp.setLooping(false);mp.setVolume(1f,1f);boolean hasAudio=false;if(Build.VERSION.SDK_INT>=16){for(MediaPlayer.TrackInfo track:mp.getTrackInfo()){if(track.getTrackType()==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)hasAudio=true;}}Log.d("PS5Launcher","intro prepared; audio track="+hasAudio);if(introRequested&&!screenOff&&!introAudioStarted){introAudioStarted=true;requestLauncherAudioFocus();playStartupSound();introVideo.start();}});
        introVideo.setOnCompletionListener(mp->finishIntro());
        introVideo.setOnErrorListener((mp,what,extra)->{finishIntro();return true;});
        powerReceiver=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){String a=intent.getAction();if(Intent.ACTION_SCREEN_OFF.equals(a)){screenOff=true;wakeIntroPending=true;stopLauncherAudio(true);}else if(Intent.ACTION_SCREEN_ON.equals(a)){screenOff=false;}}};
        IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);registerReceiver(powerReceiver,filter);
        startIntroSequence();
    }
    void loadSounds() {
        AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        sounds = new SoundPool.Builder().setAudioAttributes(attrs).setMaxStreams(4).build();
        int[] ids={R.raw.sfx_17,R.raw.sfx_11,R.raw.sfx_05,R.raw.sfx_28,R.raw.sfx_36}; String[] names={"focus","enter","cancel","home","switch"};
        for(int i=0;i<names.length;i++){MediaPlayer mp=MediaPlayer.create(this,ids[i]);if(mp!=null){mp.setVolume(.9f,.9f);sfxPlayers.put(names[i],mp);}}
    }
    void sound(String name) { MediaPlayer mp=sfxPlayers.get(name); if(mp!=null){try{if(getPreferences(0).getBoolean("muted",false)||screenOff)return;requestLauncherAudioFocus();if(mp.isPlaying())mp.seekTo(0);float v=getPreferences(0).getFloat("ui_volume",.9f);mp.setVolume(v,v);mp.start();}catch(Exception ignored){}} }

    void fitVideo(VideoView view, MediaPlayer mp) {
        view.post(() -> { int vw=view.getWidth(), vh=view.getHeight(), iw=mp.getVideoWidth(), ih=mp.getVideoHeight(); if(vw>0&&vh>0&&iw>0&&ih>0){float vr=vw/(float)vh, ir=iw/(float)ih; int mode=getPreferences(0).getInt("video_mode",0); float sx,sy; if(mode==1){float s=Math.min(vr/ir,1f);sx=s;sy=s;} else if(mode==2){sx=vr/ir;sy=1f;} else {sx=Math.max(vr/ir,1f);sy=Math.max(ir/vr,1f);} view.setScaleX(sx); view.setScaleY(sy);} });
    }
    String videoModeName(){int m=getPreferences(0).getInt("video_mode",0);return m==1?"Fit (tanpa crop)":m==2?"Stretch": "Full layar / 20:9";}
    void cycleVideoMode(){int m=(getPreferences(0).getInt("video_mode",0)+1)%3;getPreferences(0).edit().putInt("video_mode",m).apply();if(launcher!=null){launcher.page=2;launcher.invalidate();}setupBackgroundVideo();}
    void requestLauncherAudioFocus(){
        if(audioManager==null||audioFocusHeld)return;
        AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        AudioManager.OnAudioFocusChangeListener listener=focus->{if(focus==AudioManager.AUDIOFOCUS_LOSS){Log.w("PS5Launcher","Audio Focus hilang permanen");stopLauncherAudio(false);}else if(focus==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT||focus==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK){Log.d("PS5Launcher","Audio Focus sementara; intro tidak dihentikan");}};
        int result;
        if(Build.VERSION.SDK_INT>=26){audioFocusRequest=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).setAcceptsDelayedFocusGain(false).setOnAudioFocusChangeListener(listener).build();result=audioManager.requestAudioFocus(audioFocusRequest);}else{result=audioManager.requestAudioFocus(listener,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);}
        audioFocusHeld=result==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }
    void abandonLauncherAudioFocus(){if(audioManager==null||!audioFocusHeld)return;if(Build.VERSION.SDK_INT>=26&&audioFocusRequest!=null)audioManager.abandonAudioFocusRequest(audioFocusRequest);audioFocusHeld=false;}
    void stopLauncherAudio(boolean stopIntro){
        try{if(homeMusic!=null&&homeMusic.isPlaying())homeMusic.pause();}catch(Exception ignored){}
        try{if(startup!=null&&startup.isPlaying()){startup.pause();startup.seekTo(0);}}catch(Exception ignored){}
        for(MediaPlayer mp:sfxPlayers.values()){try{if(mp.isPlaying()){mp.pause();mp.seekTo(0);}}catch(Exception ignored){}}
        if(stopIntro&&introVideo!=null){try{if(introVideo.isPlaying())introVideo.pause();}catch(Exception ignored){}introRequested=false;introAudioStarted=false;}
        abandonLauncherAudioFocus();
    }
    void startHomeMusic(){if(screenOff||!resumed||getPreferences(0).getBoolean("muted",false)||!pref("home_music_enabled",true)||getPreferences(0).getInt("battery_mode",0)==2)return;requestLauncherAudioFocus();if(homeMusic==null)homeMusic=MediaPlayer.create(this,R.raw.home_theme);if(homeMusic!=null){float v=getPreferences(0).getFloat("home_volume",.85f);homeMusic.setLooping(true);homeMusic.setVolume(v,v);if(!homeMusic.isPlaying())homeMusic.start();}}
    void playStartupSound(){if(getPreferences(0).getBoolean("muted",false)){Log.d("PS5Launcher","startup.mp3 dilewati karena mute aktif");return;}if(startup==null){startup=MediaPlayer.create(this,R.raw.startup);if(startup==null){Log.e("PS5Launcher","startup.mp3 tidak tersedia saat playback");return;}}try{float v=getPreferences(0).getFloat("startup_volume",.9f);if(v<=0f){Log.w("PS5Launcher","startup_volume bernilai 0");return;}startup.setVolume(Math.min(1f,v),Math.min(1f,v));startup.seekTo(0);startup.start();Log.d("PS5Launcher","startup.mp3 mulai, volume="+v);}catch(Exception e){Log.e("PS5Launcher","startup.mp3 gagal start",e);}}
    void startIntroSequence(){if(screenOff)return;if(!pref("startup_intro_enabled",true)){finishIntro();return;}introRequested=true;introAudioStarted=false;if(launcher!=null)launcher.setVisibility(View.INVISIBLE);if(introVideo!=null){introVideo.setVisibility(View.VISIBLE);try{introVideo.stopPlayback();}catch(Exception ignored){}introVideo.setVideoURI(Uri.parse("android.resource://"+getPackageName()+"/"+R.raw.intro));}}
    void finishIntro(){introRequested=false;introAudioStarted=false;try{if(startup!=null&&startup.isPlaying()){startup.pause();startup.seekTo(0);}}catch(Exception ignored){}if(introVideo!=null)introVideo.setVisibility(View.GONE);if(launcher!=null){launcher.setVisibility(View.VISIBLE);launcher.page=0;launcher.profileStart=System.currentTimeMillis();launcher.invalidate();}if(resumed&&!screenOff){startHomeMusic();}}
    boolean pref(String key,boolean def){return getPreferences(0).getBoolean(key,def);}
    int batteryPercent(){Intent i=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));if(i==null)return -1;int level=i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=i.getIntExtra(BatteryManager.EXTRA_SCALE,-1);return level>=0&&scale>0?Math.round(level*100f/scale):-1;}
    String batteryModeName(){int n=getPreferences(0).getInt("battery_mode",0);return n==1?"Battery Saver":n==2?"Ultra Battery Saver":"Normal";}
    boolean uiAnimationsEnabled(){return pref("ui_animations",true)&&getPreferences(0).getInt("battery_mode",0)==0;}
    long animationFrameDelay(){int n=getPreferences(0).getInt("animation_fps",2);return n==0?66:n==1?33:16;}
    void applyBatterySettings(){if(!pref("video_wallpaper",true)){if(backgroundVideo!=null){try{backgroundVideo.stopPlayback();}catch(Exception ignored){}backgroundVideo.setVisibility(View.GONE);}}else if(resumed&&!screenOff)setupBackgroundVideo();if(!pref("home_music_enabled",true)){try{if(homeMusic!=null&&homeMusic.isPlaying())homeMusic.pause();}catch(Exception ignored){}}else if(resumed&&launcher!=null&&launcher.page==1)startHomeMusic();if(!pref("startup_intro_enabled",true)&&introRequested)finishIntro();if(launcher!=null){launcher.setLayerType(getPreferences(0).getInt("battery_mode",0)==2?View.LAYER_TYPE_SOFTWARE:View.LAYER_TYPE_HARDWARE,null);launcher.invalidate();}}
    void setupBackgroundVideo() {
        if (backgroundVideo == null) return;
        if(!pref("video_wallpaper",true)||getPreferences(0).getInt("battery_mode",0)>=1||getPreferences(0).getInt("background_type",0)!=1){try{backgroundVideo.stopPlayback();}catch(Exception ignored){}backgroundVideo.setVisibility(View.GONE);return;}
        String uri=getPreferences(0).getString("background_video","");
        if (uri.isEmpty()) uri="android.resource://"+getPackageName()+"/"+R.raw.background_loop;
        try {
            backgroundVideo.setVideoURI(Uri.parse(uri));
            backgroundVideo.setOnPreparedListener(mp->{fitVideo(backgroundVideo,mp);mp.setLooping(true);float bv=getPreferences(0).getBoolean("background_video_muted",true)?0f:1f;mp.setVolume(bv,bv);backgroundVideo.start();});
            backgroundVideo.setVisibility(View.VISIBLE);
        } catch(Exception e) { backgroundVideo.setVisibility(View.GONE); }
    }
    void chooseBackground() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("video/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, 44);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==44 && resultCode==RESULT_OK && data!=null && data.getData()!=null){Uri uri=data.getData();try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));}catch(Exception ignored){}getPreferences(0).edit().putString("background_video",uri.toString()).putInt("background_type",1).apply();setupBackgroundVideo();if(launcher!=null){launcher.page=4;launcher.invalidate();}sound("enter");}
        else if(requestCode==45 && resultCode==RESULT_OK && data!=null && data.getData()!=null){Uri uri=data.getData();try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));}catch(Exception ignored){}currentProfile().image=uri.toString();saveProfiles();if(launcher!=null){launcher.profile=currentProfile().name;launcher.invalidate();}sound("enter");}
    }
    void chooseLauncher() {
        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
        catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    void profileDialog(){final EditText input=new EditText(this);input.setSingleLine(true);input.setHint("Nama profil");input.setTextColor(Color.WHITE);input.setHintTextColor(0xffb8c8d8);AlertDialog dialog=new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle("Pengguna Baru").setMessage("Buat profil launcher kamu").setView(input).setNegativeButton("Batal",null).setPositiveButton("Simpan",(d,w)->{String name=input.getText().toString().trim();if(!name.isEmpty()){profiles.add(new UserProfile(name,""));activeProfile=profiles.size()-1;saveProfiles();launcher.profile=name;launcher.page=0;launcher.profileStart=System.currentTimeMillis();launcher.invalidate();chooseProfileImage();sound("enter");}}).create();dialog.setOnShowListener(x->{input.requestFocus();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);});dialog.show();}
    void editCurrentProfile(){final EditText input=new EditText(this);input.setSingleLine(true);input.setText(currentProfile().name);input.setTextColor(Color.WHITE);new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK).setTitle("Edit Profil").setView(input).setNegativeButton("Hapus",(d,w)->{if(profiles.size()>1){profiles.remove(activeProfile);activeProfile=Math.max(0,activeProfile-1);saveProfiles();launcher.profile=currentProfile().name;launcher.invalidate();}}).setNeutralButton("Foto",(d,w)->chooseProfileImage()).setPositiveButton("Simpan",(d,w)->{String n=input.getText().toString().trim();if(!n.isEmpty()){currentProfile().name=n;saveProfiles();launcher.profile=n;launcher.invalidate();}}).show();}

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (launcher != null && launcher.handleControllerKey(keyCode)) return true;
        return super.onKeyDown(keyCode, event);
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(pref("video_wallpaper",true))setupBackgroundVideo();if(wakeIntroPending&&!screenOff){wakeIntroPending=false;startIntroSequence();}}
    @Override protected void onPause(){resumed=false;stopLauncherAudio(true);if(backgroundVideo!=null){try{backgroundVideo.stopPlayback();}catch(Exception ignored){}backgroundVideo.setVisibility(View.GONE);}super.onPause();}
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(!hasFocus&&resumed&&!screenOff&&!introRequested)stopLauncherAudio(false);}
    @Override protected void onDestroy(){stopLauncherAudio(true);if(powerReceiver!=null){try{unregisterReceiver(powerReceiver);}catch(Exception ignored){}}if(introVideo!=null)introVideo.stopPlayback();if(backgroundVideo!=null)backgroundVideo.stopPlayback();if(homeMusic!=null){homeMusic.stop();homeMusic.release();}for(MediaPlayer mp:sfxPlayers.values()){try{mp.stop();mp.release();}catch(Exception ignored){}}if(startup!=null){startup.stop();startup.release();}if(sounds!=null)sounds.release();super.onDestroy();}

    void drawAnimatedBackground(Canvas c,float time){drawAnimatedBackground(c,time,getPreferences(0).getInt("animated_background",0));}
    void drawAnimatedBackground(Canvas c,float time,int mode){float speed=.5f+getPreferences(0).getInt("background_speed",1)*.35f;float t=time*speed/1000f;int w=c.getWidth(),h=c.getHeight();Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);int brightness=getPreferences(0).getInt("background_brightness",3);int dim=Math.max(0,brightness-3)*18;p.setShader(null);c.drawColor(Color.rgb(Math.max(0,3-dim),Math.max(0,12-dim),Math.max(0,28-dim)));if(mode==0){p.setShader(new LinearGradient(0,0,w,h,0xff063d70,0xff06152c,Shader.TileMode.MIRROR));for(int i=0;i<5;i++){Path path=new Path();path.moveTo(0,h*(.15f+i*.17f));for(int x=0;x<=w;x+=80)path.lineTo(x,h*(.15f+i*.17f)+(float)Math.sin(t*1.3+i+x*.008)*35);path.lineTo(w,h);path.lineTo(0,h);path.close();c.drawPath(path,p);}p.setShader(null);}else if(mode==1){for(int i=0;i<90;i++){float x=(i*97+t*18*(i%3+1))%w,y=(i*53+t*9*(i%4+1))%h;p.setColor(0x663c78b5);c.drawCircle(x,y,1+(i%3),p);}}else if(mode==2){p.setShader(new RadialGradient(w*.55f+(float)Math.sin(t)*100,h*.4f,Math.max(w,h)*.7f,new int[]{0xff2c7d91,0xff173d70,0xff061326},null,Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);p.setShader(null);}else if(mode==3){for(int i=0;i<45;i++){float x=(i*137+t*65*(i%2+1))%w,y=(i*71+t*37*(i%3+1))%h;p.setColor((i%2==0)?0x9950d8ff:0x995b35d8);c.drawCircle(x,y,2+(i%4),p);}}else{p.setShader(new LinearGradient(0,0,w,h,0xff101b4f,0xff081326,Shader.TileMode.MIRROR));c.drawRect(0,0,w,h,p);p.setShader(null);for(int i=0;i<7;i++){p.setColor(0x2240bfff);c.drawCircle(w*(.1f+i*.16f)+(float)Math.sin(t+i)*40,h*.5f,90+i*12,p);}}}
    void drawBackgroundPreview(Canvas c,int mode,float l,float t,float r,float b){Paint pp=new Paint(Paint.ANTI_ALIAS_FLAG);int save=c.save();c.clipRect(l,t,r,b);pp.setColor(0xff061326);c.drawRect(l,t,r,b,pp);float now=System.currentTimeMillis()/1000f;float w=r-l,h=b-t;if(mode==0){pp.setColor(0xff176bc1);for(int i=0;i<4;i++){Path path=new Path();path.moveTo(l,t+h*(.25f+i*.18f));for(int x=0;x<=w;x+=12)path.lineTo(l+x,t+h*(.25f+i*.18f)+(float)Math.sin(now*1.4+i+x*.05)*8);path.lineTo(r,b);path.lineTo(l,b);path.close();c.drawPath(path,pp);}}else if(mode==1){for(int i=0;i<24;i++){float x=l+(i*17+now*12*(i%3+1))%w,y=t+(i*11+now*8*(i%4+1))%h;pp.setColor(0xff8bc9ff);c.drawCircle(x,y,1+i%2,pp);}}else if(mode==2){pp.setShader(new RadialGradient(l+w*.5f+(float)Math.sin(now)*w*.15f,t+h*.45f,h,new int[]{0xff55b9cf,0xff623b9b,0xff07152d},null,Shader.TileMode.CLAMP));c.drawRect(l,t,r,b,pp);pp.setShader(null);}else if(mode==3){for(int i=0;i<18;i++){float x=l+(i*31+now*35*(i%2+1))%w,y=t+(i*19+now*22*(i%3+1))%h;pp.setColor(i%2==0?0xff62ddff:0xffb45cff);c.drawCircle(x,y,2+i%3,pp);}}else{pp.setShader(new LinearGradient(l,t,r,b,0xff14235e,0xff741d62,Shader.TileMode.MIRROR));c.drawRect(l,t,r,b,pp);pp.setShader(null);for(int i=0;i<4;i++){pp.setColor(0x4494d9ff);c.drawCircle(l+w*(.2f+i*.22f)+(float)Math.sin(now+i)*10,t+h*.5f,20+i*5,pp);}}c.restoreToCount(save);}
    class LauncherView extends View {
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); Paint pPreview=new Paint(Paint.ANTI_ALIAS_FLAG); Paint stroke=new Paint(Paint.ANTI_ALIAS_FLAG);
        Bitmap background; String profile; int page=-1; long introStart=System.currentTimeMillis(); long profileStart=0, transitionStart=0; int focusRow=1, focusTab=0; float focusAnim=0f; float stickX,stickY; boolean dragging=false; int lastStickDir=0;
        ArrayList<ResolveInfo> apps=new ArrayList<>(); int selected=0, appPage=0;
        String[] tabs={"HOME","MEDIA","LIBRARY","SETTINGS"};
        LauncherView(Context c){super(c); setFocusable(true); profile=getPreferences(0).getString("profile","");
            background=BitmapFactory.decodeResource(getResources(),R.drawable.launcher_background); loadApps();
            stroke.setStyle(Paint.Style.STROKE); stroke.setStrokeWidth(2); stroke.setColor(0x88b9ddff);
        }
        void loadApps(){ Intent q=new Intent(Intent.ACTION_MAIN);q.addCategory(Intent.CATEGORY_LAUNCHER); PackageManager pm=getPackageManager();
            for(ResolveInfo r:pm.queryIntentActivities(q,0)) if(!r.activityInfo.packageName.equals(getPackageName())) apps.add(r);
            Collections.sort(apps,(a,b)->a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));
        }
        void txt(Canvas c,String text,float x,float y,float size,boolean bold){p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);p.setTextSize(size);p.setTypeface(bold?Typeface.create("sans",Typeface.BOLD):Typeface.create("sans",Typeface.NORMAL));c.drawText(text,x,y,p);}
        void center(Canvas c,String text,float x,float y,float size,boolean bold){p.setTextSize(size);p.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);txt(c,text,x-p.measureText(text)/2,y,size,bold);}
        void round(Canvas c,float l,float t,float r,float b,float rad,int color){p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawRoundRect(l,t,r,b,rad,rad,p);}
        @Override protected void onDraw(Canvas c){super.onDraw(c); if(page==-1){drawIntro(c);if(uiAnimationsEnabled())postInvalidateDelayed(animationFrameDelay()); return;} if(backgroundVideo.getVisibility()!=View.VISIBLE && getPreferences(0).getInt("background_type",0)==0){drawAnimatedBackground(c,System.currentTimeMillis());} else if(backgroundVideo.getVisibility()!=View.VISIBLE && background!=null){Rect src=new Rect(0,0,background.getWidth(),background.getHeight());float scale=Math.max(getWidth()/(float)background.getWidth(),getHeight()/(float)background.getHeight());float w=background.getWidth()*scale,h=background.getHeight()*scale;RectF dst=new RectF((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);c.drawBitmap(background,src,dst,p);} int brightness=getPreferences(0).getInt("background_brightness",3);int overlayAlpha=Math.max(35,150-brightness*18);c.drawColor((pref("reduce_visual_effects",false)||getPreferences(0).getInt("battery_mode",0)>=1)?0xcc061726:Color.argb(overlayAlpha,6,23,38)); if(page==0)drawProfile(c); else if(page==1)drawHome(c); else if(page==2)drawSettings(c); else if(page==3)drawBatterySettings(c); else drawPersonalization(c);if(page==4&&uiAnimationsEnabled())postInvalidateDelayed(animationFrameDelay()); }
        float controlScale(){return .78f + getPreferences(0).getInt("control_size",1)*.22f;}
        float controlAlpha(){return .35f + getPreferences(0).getInt("control_alpha",2)*.2f;}
        void animateFocus(){focusAnim=Math.min(1f,focusAnim+.16f);postInvalidateOnAnimation();}
        boolean handleControllerKey(int key){
            if(page==0){if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_BUTTON_A){page=1;transitionStart=System.currentTimeMillis();sound("home");invalidate();return true;}return false;}
            if(page==3){if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_BUTTON_B){page=2;sound("home");invalidate();return true;}if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_BUTTON_A){page=2;sound("home");invalidate();return true;}return true;}
            if(page==2){if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_BUTTON_B){page=1;sound("home");invalidate();return true;}if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN){return true;}if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_BUTTON_A){page=1;sound("enter");invalidate();return true;}return false;}
            if(key==KeyEvent.KEYCODE_DPAD_LEFT){if(focusRow==0){focusTab=(focusTab+tabs.length-1)%tabs.length;}else selected=Math.max(0,selected-1);sound("focus");focusAnim=0;invalidate();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT){if(focusRow==0){focusTab=(focusTab+1)%tabs.length;}else selected=Math.min(Math.max(0,apps.size()-1),selected+1);sound("focus");focusAnim=0;invalidate();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_UP){focusRow=0;sound("focus");focusAnim=0;invalidate();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_DOWN){focusRow=1;sound("focus");focusAnim=0;invalidate();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_BUTTON_A){if(focusRow==0&&focusTab==3){page=2;}else if(focusRow==1)openSelected();sound("enter");invalidate();return true;}
            if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_BUTTON_B){page=0;sound("cancel");invalidate();return true;}
            return false;
        }
        void drawIntro(Canvas c){
            long elapsed=System.currentTimeMillis()-introStart;
            float t=Math.min(1f,elapsed/3200f);
            c.drawColor(Color.rgb(3,10,20));
            float cx=getWidth()/2f, cy=getHeight()/2f;
            p.setShader(new RadialGradient(cx,cy,Math.max(getWidth(),getHeight())*.65f,
                    new int[]{0xff164d76,0xff071522,0xff030a14},null,Shader.TileMode.CLAMP));
            c.drawRect(0,0,getWidth(),getHeight(),p); p.setShader(null);
            float sweep=(float)(Math.sin(elapsed/380.0)*.5+.5);
            p.setColor(Color.argb((int)(50+80*sweep),70,190,255));
            c.drawCircle(cx,cy,90+110*sweep,p);
            int alpha=(int)(255*Math.min(1f,elapsed/850f));
            p.setColor(Color.argb(alpha,255,255,255));
            p.setTextSize(Math.min(getWidth(),getHeight())*.15f);p.setTypeface(Typeface.DEFAULT_BOLD);
            String mark="PS";c.drawText(mark,cx-p.measureText(mark)/2,cy+38,p);
            int lineAlpha=(int)(255*Math.max(0,Math.min(1,(elapsed-700)/900f)));
            p.setColor(Color.argb(lineAlpha,120,205,255));c.drawRect(cx-105,cy+65,cx+105,cy+69,p);
            int labelAlpha=(int)(255*Math.max(0,Math.min(1,(elapsed-1150)/900f)));
            p.setColor(Color.argb(labelAlpha,225,245,255));p.setTextSize(18);p.setTypeface(Typeface.DEFAULT);
            String label="PS5 LAUNCHER";c.drawText(label,cx-p.measureText(label)/2,cy+110,p);
            if(elapsed>3000){page=0;introStart=0;invalidate();}
        }
        void drawProfileImage(Canvas c,UserProfile u,float cx,float cy,float size){if(u==null||u.image==null||u.image.isEmpty())return;try{Bitmap b=BitmapFactory.decodeStream(getContentResolver().openInputStream(Uri.parse(u.image)));if(b!=null){Rect src=new Rect(0,0,b.getWidth(),b.getHeight());RectF dst=new RectF(cx-size/2,cy-size/2,cx+size/2,cy+size/2);c.drawBitmap(b,src,dst,p);}}catch(Exception ignored){}}
        void drawProfile(Canvas c){float fade=profileStart==0?1f:Math.min(1f,(System.currentTimeMillis()-profileStart)/500f);if(fade<1f)postInvalidateOnAnimation();p.setAlpha((int)(255*fade));center(c,"Selamat datang!",getWidth()/2,80,30,false);center(c,"Pilih profil",getWidth()/2,122,21,false);float cy=getHeight()/2-10;int shown=Math.min(4,profiles.size());for(int i=0;i<shown;i++){float cx=getWidth()/2+(i-(shown-1)/2f)*190;boolean active=i==activeProfile;round(c,cx-75,cy-80,cx+75,cy+70,75,active?0xff267fc7:0x553e6174);drawProfileImage(c,profiles.get(i),cx,cy-5,120);center(c,profiles.get(i).name,cx,cy+112,18,false);}round(c,getWidth()/2-75,cy+145,getWidth()/2+75,cy+195,18,0xff176bc1);center(c,"+ Profil",getWidth()/2,cy+177,16,true);txt(c,"◉  PS5 LAUNCHER",32,getHeight()-34,16,true);p.setAlpha(255);}
        void drawPersonalization(Canvas c){txt(c,"PERSONALIZATION",32,72,30,true);txt(c,"Animated Background",32,115,18,true);String[] names={"PS5 Blue Waves","Midnight Galaxy","Aurora Flow","Neon Particles","Cinematic Abstract"};for(int i=0;i<5;i++){float x=32+i*105;drawBackgroundPreview(c,i,x,135,x+95,205);if(i==getPreferences(0).getInt("animated_background",0)&&getPreferences(0).getInt("background_type",0)==0){stroke.setColor(0xffb8f0ff);stroke.setStrokeWidth(3);c.drawRoundRect(x,135,x+95,205,12,12,stroke);}center(c,names[i].substring(0,Math.min(8,names[i].length())),x+47,222,10,true);}round(c,32,240,300,290,14,0xff176bc1);center(c,"Use Animated Background",166,272,14,true);round(c,32,305,300,355,14,0xff176bc1);center(c,"Choose Device Video",166,337,14,true);round(c,315,240,520,290,14,0xff31495b);center(c,"Reset PS5 Blue",417,272,14,true);txt(c,"Speed: "+(getPreferences(0).getInt("background_speed",1)+1),32,400,15,false);round(c,200,370,520,420,14,0xff176bc1);center(c,"Change Speed",360,402,14,true);txt(c,"Brightness: "+getPreferences(0).getInt("background_brightness",3),32,460,15,false);round(c,200,430,520,480,14,0xff176bc1);center(c,"Change Brightness",360,462,14,true);txt(c,"Video audio: "+(getPreferences(0).getBoolean("background_video_muted",true)?"Muted":"Unmuted"),32,520,15,false);round(c,200,490,520,540,14,0xff176bc1);center(c,"Toggle Video Audio",360,522,14,true);round(c,32,580,520,630,14,0xff176bc1);center(c,"Manage Current Profile",276,612,15,true);round(c,32,665,520,715,14,0xff176bc1);center(c,"Kembali ke Settings",276,697,15,true);}
        void drawHome(Canvas c){float tr=transitionStart==0?1f:Math.min(1f,(System.currentTimeMillis()-transitionStart)/420f);if(tr<1f)postInvalidateOnAnimation();p.setAlpha((int)(255*tr));txt(c,"◉  PLAYSTATION",32,45,18,true);txt(c,profile.isEmpty()?"akbar":profile,getWidth()-170,45,16,true);for(int i=0;i<tabs.length;i++){float x=160+i*100;boolean active=focusRow==0&&focusTab==i;txt(c,tabs[i],x,45,15,active);if(active){stroke.setColor(0xff8edbff);stroke.setStrokeWidth(3);c.drawLine(x,53,x+Math.min(78,p.measureText(tabs[i])),53,stroke);}}txt(c,focusTab==0?"HOME":tabs[focusTab],32,112,34,true);txt(c,focusTab==0?"All applications":"Content available on this device",32,145,16,false);if(focusTab==0)drawAppCarousel(c);else if(focusTab==1)drawMediaCards(c);else if(focusTab==2)drawLibraryCards(c);if(getPreferences(0).getBoolean("controls_visible",true)){drawDpad(c);drawButtons(c);}p.setAlpha(255);if(uiAnimationsEnabled())postInvalidateDelayed(animationFrameDelay());}
        void drawAppCarousel(Canvas c){float left=32,top=185,w=Math.min(240,getWidth()/4f),gap=18;int start=Math.max(0,Math.min(Math.max(0,apps.size()-6),selected-2));int count=Math.min(6,Math.max(0,apps.size()-start));for(int i=0;i<count;i++){int index=start+i;float x=left+i*(w+gap);boolean focus=index==selected;float pulse=focus&&uiAnimationsEnabled()?(float)(1.0+.025*Math.sin(System.currentTimeMillis()/180.0)):1f;float cx=x+w/2,cy=top+75,ww=w*pulse,hh=150*pulse;round(c,cx-ww/2,cy-hh/2,cx+ww/2,cy+hh/2,18,focus?0xff267fc7:0xcc153a58);if(focus){stroke.setStrokeWidth(3);stroke.setColor(0xffb8f0ff);c.drawRoundRect(cx-ww/2,cy-hh/2,cx+ww/2,cy+hh/2,18,18,stroke);}ResolveInfo r=apps.get(index);String name=r.loadLabel(getPackageManager()).toString();Drawable icon=r.loadIcon(getPackageManager());if(icon!=null){icon.setBounds((int)(cx-32),(int)(top+18),(int)(cx+32),(int)(top+82));icon.setAlpha(255);icon.draw(c);}center(c,name,cx,top+112,15,true);}}
        void drawMediaCards(Canvas c){ArrayList<ResolveInfo> media=new ArrayList<>();for(ResolveInfo r:apps){String n=r.loadLabel(getPackageManager()).toString().toLowerCase(Locale.US);if(n.contains("photo")||n.contains("gallery")||n.contains("video")||n.contains("music")||n.contains("spotify")||n.contains("youtube"))media.add(r);}if(media.isEmpty()){txt(c,"Tidak ada aplikasi media terdeteksi",32,230,20,true);txt(c,"Pasang aplikasi media untuk menampilkannya di sini.",32,265,15,false);return;}for(int i=0;i<Math.min(6,media.size());i++){ResolveInfo r=media.get(i);float x=32+i*135;round(c,x,190,x+115,330,16,i==selected?0xff267fc7:0xcc153a58);Drawable d=r.loadIcon(getPackageManager());if(d!=null){d.setBounds((int)x+35,215,(int)x+80,260);d.draw(c);}center(c,r.loadLabel(getPackageManager()).toString(),x+57,295,12,true);}}
        void drawLibraryCards(Canvas c){PackageManager pm=getPackageManager();ResolveInfo play=null;for(ResolveInfo r:apps)if(r.activityInfo.packageName.equals("com.android.vending")){play=r;break;}if(play!=null){round(c,32,190,220,330,16,0xff267fc7);Drawable d=play.loadIcon(pm);if(d!=null){d.setBounds(100,215,150,265);d.draw(c);}center(c,"Play Store",126,300,16,true);}else{txt(c,"Google Play Store tidak tersedia",32,230,20,true);}round(c,245,190,435,330,16,0xcc153a58);center(c,"Web Library",340,250,18,true);center(c,"Browser shortcut",340,285,13,false);}
        void drawSettings(Canvas c){txt(c,"SETTINGS",32,72,30,true);txt(c,"Launcher default",32,125,19,true);round(c,32,145,390,198,16,0xff176bc1);center(c,"Pilih launcher default",211,180,15,true);round(c,32,215,390,268,16,0xff176bc1);center(c,"Video display: "+videoModeName(),211,250,15,true);round(c,32,285,390,338,16,0xff176bc1);center(c,"Rasio: "+videoModeName(),211,320,15,true);round(c,32,355,390,408,16,0xff176bc1);center(c,"Ukuran kontrol: "+stickSizeName(),211,390,15,true);round(c,32,425,390,478,16,0xff176bc1);center(c,"Kontrol: "+(getPreferences(0).getBoolean("controls_visible",true)?"Tampil":"Sembunyi"),211,460,15,true);round(c,32,485,390,535,16,0xff176bc1);center(c,"Transparansi: "+Math.round(controlAlpha()*100)+"%",211,518,14,true);round(c,32,550,200,600,16,0xff176bc1);center(c,"Startup +",116,582,14,true);round(c,215,550,390,600,16,0xff176bc1);center(c,"UI SFX +",302,582,14,true);round(c,32,608,200,658,16,0xff176bc1);center(c,"Home Music +",116,640,14,true);round(c,215,608,390,658,16,0xff176bc1);center(c,getPreferences(0).getBoolean("muted",false)?"Unmute":"Mute",302,640,14,true);txt(c,"Startup "+Math.round(getPreferences(0).getFloat("startup_volume",.9f)*100)+"%   Home "+Math.round(getPreferences(0).getFloat("home_volume",.85f)*100)+"%   UI "+Math.round(getPreferences(0).getFloat("ui_volume",.9f)*100)+"%",32,685,13,false);round(c,32,700,390,750,16,0xff176bc1);center(c,"Battery & Performance",211,732,15,true);round(c,32,765,390,815,16,0xff176bc1);center(c,"Personalization",211,797,15,true);round(c,32,830,390,880,16,0xff176bc1);center(c,"Kembali ke Home",211,862,15,true);}
        boolean settingDefault(String key){return !key.equals("background_activity")&&!key.equals("reduce_visual_effects");}
        void toggleRow(Canvas c,String label,String key,float y){boolean v=pref(key,settingDefault(key));txt(c,label,32,y+31,16,true);round(c,300,y,520,y+48,14,v?0xff176bc1:0xff31495b);center(c,v?"ON":"OFF",410,y+31,14,true);}
        void drawBatterySettings(Canvas c){txt(c,"BATTERY & PERFORMANCE",32,72,28,true);round(c,32,92,520,142,16,0xff176bc1);center(c,"Mode: "+batteryModeName(),276,124,16,true);toggleRow(c,"Video Wallpaper","video_wallpaper",160);toggleRow(c,"Home Music","home_music_enabled",215);toggleRow(c,"UI Animations","ui_animations",270);toggleRow(c,"Startup Intro","startup_intro_enabled",325);toggleRow(c,"Background Activity","background_activity",380);toggleRow(c,"Reduce Visual Effects","reduce_visual_effects",435);round(c,32,500,250,548,14,0xff176bc1);center(c,"Animation: "+(getPreferences(0).getInt("animation_quality",2)==0?"Low":getPreferences(0).getInt("animation_quality",2)==1?"Medium":"High"),141,531,14,true);round(c,270,500,520,548,14,0xff176bc1);int fps=getPreferences(0).getInt("animation_fps",2);center(c,"Frame rate: "+(fps==0?"15":fps==1?"30":"60")+" FPS",395,531,14,true);txt(c,"Battery: "+(batteryPercent()<0?"Data unavailable":batteryPercent()+"%"),32,590,15,false);txt(c,"Wallpaper: "+(pref("video_wallpaper",true)?"Active":"Stopped")+"   Music: "+(pref("home_music_enabled",true)?"Enabled":"Disabled"),32,620,14,false);txt(c,"Background activity: "+(pref("background_activity",false)?"Allowed":"Stopped when hidden"),32,650,14,false);txt(c,"Video stops when launcher hidden: Yes",32,680,14,false);txt(c,"Audio stops when launcher inactive: Yes",32,710,14,false);round(c,32,755,520,805,16,0xff176bc1);center(c,"Kembali ke Settings",276,787,15,true);}
        float stickScale(){return controlScale();}
        String stickSizeName(){int n=getPreferences(0).getInt("control_size",1);return n==0?"Kecil":n==2?"Besar":"Sedang";}
        void drawDpad(Canvas c){float bx=145,by=getHeight()-155,sc=controlScale(),cell=58*sc;int a=(int)(255*controlAlpha());p.setAlpha(a);round(c,bx-cell*1.7f,by-cell*1.7f,bx+cell*1.7f,by+cell*1.7f,26*sc,0x995b7890);p.setColor(0xffc8e6f2);round(c,bx-cell*.55f,by-cell*1.45f,bx+cell*.55f,by-cell*.25f,12,0xff6e9eb9);round(c,bx-cell*.55f,by+cell*.25f,bx+cell*.55f,by+cell*1.45f,12,0xff6e9eb9);round(c,bx-cell*1.45f,by-cell*.55f,bx-cell*.25f,by+cell*.55f,12,0xff6e9eb9);round(c,bx+cell*.25f,by-cell*.55f,bx+cell*1.45f,by+cell*.55f,12,0xff6e9eb9);center(c,"▲",bx,by-cell*.7f,22,true);center(c,"▼",bx,by+cell*1.05f,22,true);center(c,"◀",bx-cell*.85f,by+8,22,true);center(c,"▶",bx+cell*.85f,by+8,22,true);p.setAlpha(255);}
        void drawButtons(Canvas c){float sc=controlScale(),bx=getWidth()-210,by=getHeight()-125;int a=(int)(255*controlAlpha());p.setAlpha(a);String[] b={"△","○","×","□"};for(int i=0;i<4;i++){float x=bx+(i%2)*90*sc,y=by+(i/2)*90*sc;p.setColor(i==0?0xff86b7d2:0xff547d99);c.drawCircle(x,y,34*sc,p);center(c,b[i],x,y+10*sc,27*sc,true);}p.setAlpha(255);}
        @Override public boolean onTouchEvent(android.view.MotionEvent e){float x=e.getX(),y=e.getY();if(e.getAction()!=MotionEvent.ACTION_DOWN)return true;
            if(page==0){float cy=getHeight()/2-10;int shown=Math.min(4,profiles.size());for(int i=0;i<shown;i++){float cx=getWidth()/2+(i-(shown-1)/2f)*190;if(Math.abs(x-cx)<80&&Math.abs(y-cy)<100){activeProfile=i;saveProfiles();profile=currentProfile().name;page=1;invalidate();sound("home");return true;}}if(y>cy+130){profileDialog();return true;}}
            if(page==1){
                if(y>50&&y<115){focusRow=0;int tab=Math.max(0,Math.min(tabs.length-1,(int)((x-160)/100)));focusTab=tab;if(tab==3){page=2;sound("enter");}else sound("focus");focusAnim=0;invalidate();return true;}
                if(getPreferences(0).getBoolean("controls_visible",true)){focusRow=1;float bx=145,by=getHeight()-155,sc=controlScale(),cell=58*sc;
                    if(Math.abs(x-bx)<cell*.7f&&y<by-cell*.2f&&y>by-cell*1.7f){selected=Math.max(0,selected-1);sound("focus");}
                    else if(Math.abs(x-bx)<cell*.7f&&y>by+cell*.2f&&y<by+cell*1.7f){selected=Math.min(Math.max(0,apps.size()-1),selected+1);sound("focus");}
                    else if(x<bx-cell*.2f&&x>bx-cell*1.7f&&Math.abs(y-by)<cell*.7f){selected=Math.max(0,selected-1);sound("focus");}
                    else if(x>bx+cell*.2f&&x<bx+cell*1.7f&&Math.abs(y-by)<cell*.7f){selected=Math.min(Math.max(0,apps.size()-1),selected+1);sound("focus");}
                    else {float buttonScale=controlScale(),abx=getWidth()-210,aby=getHeight()-125;for(int b=0;b<4;b++){float cx=abx+(b%2)*90*buttonScale,cy=aby+(b/2)*90*buttonScale;if(Math.hypot(x-cx,y-cy)<48*buttonScale){if(b==0){page=2;sound("enter");}else if(b==1){page=1;sound("home");}else if(b==2){openSelected();}else{selected=(selected+1)%Math.max(1,apps.size());sound("focus");}invalidate();return true;}}}
                    invalidate();return true;
                }
                if(y>180&&y<380){focusRow=1;int start=Math.max(0,Math.min(Math.max(0,apps.size()-6),selected-2));int i=start+(int)((x-32)/258);if(i>=0&&i<apps.size()){selected=i;sound("focus");openSelected();return true;}}
            } else if(page==4){
                if(y>125&&y<215){int i=Math.max(0,Math.min(4,(int)((x-32)/105)));getPreferences(0).edit().putInt("animated_background",i).putInt("background_type",0).apply();setupBackgroundVideo();invalidate();sound("switch");return true;}if(y>235&&y<300&&x<305){getPreferences(0).edit().putInt("background_type",0).apply();setupBackgroundVideo();invalidate();return true;}if(y>300&&y<365){chooseBackground();return true;}if(y>235&&y<300&&x>305){getPreferences(0).edit().putInt("animated_background",0).putInt("background_type",0).apply();setupBackgroundVideo();invalidate();return true;}if(y>365&&y<430){getPreferences(0).edit().putInt("background_speed",(getPreferences(0).getInt("background_speed",1)+1)%3).apply();invalidate();return true;}if(y>425&&y<490){getPreferences(0).edit().putInt("background_brightness",(getPreferences(0).getInt("background_brightness",3)+1)%6).apply();invalidate();return true;}if(y>485&&y<555){boolean m=!getPreferences(0).getBoolean("background_video_muted",true);getPreferences(0).edit().putBoolean("background_video_muted",m).apply();setupBackgroundVideo();invalidate();return true;}if(y>570&&y<640){editCurrentProfile();return true;}if(y>650&&y<730){page=2;invalidate();return true;}
            } else if(page==2){
                if(y>140&&y<210){chooseLauncher();return true;} if(y>210&&y<275){cycleVideoMode();sound("switch");return true;} if(y>280&&y<345){cycleVideoMode();sound("switch");return true;} if(y>350&&y<415){int n=(getPreferences(0).getInt("control_size",1)+1)%3;getPreferences(0).edit().putInt("control_size",n).apply();sound("switch");invalidate();return true;} if(y>420&&y<485){boolean v=!getPreferences(0).getBoolean("controls_visible",true);getPreferences(0).edit().putBoolean("controls_visible",v).apply();sound("switch");invalidate();return true;} if(y>480&&y<540){int n=(getPreferences(0).getInt("control_alpha",2)+1)%4;getPreferences(0).edit().putInt("control_alpha",n).apply();sound("switch");invalidate();return true;} if(y>540&&y<605){String key=x<205?"startup_volume":"ui_volume";float v=getPreferences(0).getFloat(key,key.equals("startup_volume")?.9f:.9f);v=v>=.95f?.3f:Math.min(1f,v+.1f);getPreferences(0).edit().putFloat(key,v).apply();if(key.equals("startup_volume")&&startup!=null)startup.setVolume(v,v);sound("switch");invalidate();return true;} if(y>605&&y<665){if(x>=205){boolean m=!getPreferences(0).getBoolean("muted",false);getPreferences(0).edit().putBoolean("muted",m).apply();if(m)stopLauncherAudio(false);else if(resumed&&page==1)startHomeMusic();}else{float v=getPreferences(0).getFloat("home_volume",.85f);v=v>=.95f?.3f:Math.min(1f,v+.1f);getPreferences(0).edit().putFloat("home_volume",v).apply();if(homeMusic!=null)homeMusic.setVolume(v,v);}sound("switch");invalidate();return true;} if(y>695&&y<755){page=3;invalidate();sound("enter");return true;} if(y>760&&y<820){page=4;invalidate();sound("enter");return true;} if(y>825&&y<890){page=1;invalidate();sound("home");return true;}
            } else if(page==3){
                if(y>90&&y<150){int n=(getPreferences(0).getInt("battery_mode",0)+1)%3;getPreferences(0).edit().putInt("battery_mode",n).apply();applyBatterySettings();sound("switch");return true;} if(y>150&&y<490){int row=(int)((y-150)/55);String[] keys={"video_wallpaper","home_music_enabled","ui_animations","startup_intro_enabled","background_activity","reduce_visual_effects"};if(row>=0&&row<keys.length){String k=keys[row];getPreferences(0).edit().putBoolean(k,!pref(k,settingDefault(k))).apply();applyBatterySettings();sound("switch");return true;}} if(y>495&&y<555&&x>260){int n=(getPreferences(0).getInt("animation_fps",2)+1)%3;getPreferences(0).edit().putInt("animation_fps",n).apply();applyBatterySettings();sound("switch");return true;} if(y>495&&y<555){int n=(getPreferences(0).getInt("animation_quality",2)+1)%3;getPreferences(0).edit().putInt("animation_quality",n).apply();applyBatterySettings();sound("switch");return true;} if(y>750&&y<830){page=2;invalidate();sound("home");return true;}
            } return true; }

        void openSelected(){if(selected<apps.size()){Intent i=getPackageManager().getLaunchIntentForPackage(apps.get(selected).activityInfo.packageName);if(i!=null){sound("enter");startActivity(i);}}}
    }
}
