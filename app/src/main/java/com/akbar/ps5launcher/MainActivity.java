package com.akbar.ps5launcher;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.media.MediaPlayer;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
    LauncherView launcher;
    SoundPool sounds;
    MediaPlayer startup;
    FrameLayout frame;
    VideoView introVideo, backgroundVideo;
    final Map<String,Integer> sfx = new HashMap<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.rgb(5,12,22));
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        loadSounds();
        frame = new FrameLayout(this);
        backgroundVideo = new VideoView(this);
        frame.addView(backgroundVideo, new FrameLayout.LayoutParams(-1,-1));
        launcher = new LauncherView(this);
        launcher.page = 0;
        launcher.setVisibility(View.INVISIBLE);
        frame.addView(launcher, new FrameLayout.LayoutParams(-1,-1));
        introVideo = new VideoView(this);
        frame.addView(introVideo, new FrameLayout.LayoutParams(-1,-1));
        setContentView(frame);
        setupBackgroundVideo();
        introVideo.setVideoURI(Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.intro));
        introVideo.setOnPreparedListener(mp -> { mp.setLooping(false); introVideo.start(); });
        introVideo.setOnCompletionListener(mp -> finishIntro());
        introVideo.setOnErrorListener((mp, what, extra) -> { finishIntro(); return true; });
        startup = MediaPlayer.create(this, R.raw.startup);
        if (startup != null) { startup.setVolume(.8f, .8f); startup.start(); }
    }

    void loadSounds() {
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        sounds = new SoundPool.Builder().setAudioAttributes(attrs).setMaxStreams(4).build();
        sfx.put("focus", sounds.load(this, R.raw.sfx_17, 1));
        sfx.put("enter", sounds.load(this, R.raw.sfx_11, 1));
        sfx.put("cancel", sounds.load(this, R.raw.sfx_05, 1));
        sfx.put("home", sounds.load(this, R.raw.sfx_28, 1));
        sfx.put("switch", sounds.load(this, R.raw.sfx_36, 1));
    }
    void sound(String name) { Integer id=sfx.get(name); if(id!=null && sounds!=null) sounds.play(id, .75f,.75f,1,0,1f); }

    void finishIntro() {
        if (introVideo != null) introVideo.setVisibility(View.GONE);
        if (launcher != null) { launcher.setVisibility(View.VISIBLE); launcher.page=0; launcher.invalidate(); }
    }
    void setupBackgroundVideo() {
        if (backgroundVideo == null) return;
        String uri=getPreferences(0).getString("background_video","");
        if (uri.isEmpty()) { backgroundVideo.setVisibility(View.GONE); return; }
        try {
            backgroundVideo.setVideoURI(Uri.parse(uri));
            backgroundVideo.setOnPreparedListener(mp->{mp.setLooping(true);mp.setVolume(0f,0f);backgroundVideo.start();});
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
        if(requestCode==44 && resultCode==RESULT_OK && data!=null && data.getData()!=null) {
            Uri uri=data.getData();
            try { int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION); getContentResolver().takePersistableUriPermission(uri,flags); } catch(Exception ignored) {}
            getPreferences(0).edit().putString("background_video",uri.toString()).apply();
            setupBackgroundVideo(); if(launcher!=null){launcher.page=1;launcher.invalidate();} sound("enter");
        }
    }
    void chooseLauncher() {
        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
        catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    void profileDialog() {
        final EditText input=new EditText(this); input.setSingleLine(true); input.setHint("Nama profil");
        input.setTextColor(Color.WHITE); input.setHintTextColor(0xffb8c8d8);
        AlertDialog dialog=new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle("Pengguna Baru").setMessage("Buat profil launcher kamu")
                .setView(input).setNegativeButton("Batal",null)
                .setPositiveButton("Simpan",(d,w)->{
                    String name=input.getText().toString().trim();
                    if(!name.isEmpty()){getPreferences(0).edit().putString("profile",name).apply();launcher.profile=name;launcher.page=1;launcher.invalidate();sound("enter");}
                }).create();
        dialog.setOnShowListener(x->{input.requestFocus();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);});
        dialog.show();
    }

    @Override protected void onDestroy(){ if(introVideo!=null)introVideo.stopPlayback(); if(backgroundVideo!=null)backgroundVideo.stopPlayback(); if(startup!=null){startup.stop();startup.release();} if(sounds!=null)sounds.release(); super.onDestroy(); }

    class LauncherView extends View {
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); Paint stroke=new Paint(Paint.ANTI_ALIAS_FLAG);
        Bitmap background; String profile; int page=-1; long introStart=System.currentTimeMillis(); float stickX,stickY; boolean dragging=false;
        ArrayList<ResolveInfo> apps=new ArrayList<>(); int selected=0;
        String[] tabs={"Games","Media","Library","Settings"};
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
        @Override protected void onDraw(Canvas c){super.onDraw(c); if(page==-1){drawIntro(c); postInvalidateOnAnimation(); return;} if(getPreferences(0).getString("background_video","").isEmpty() && background!=null){Rect src=new Rect(0,0,background.getWidth(),background.getHeight());float scale=Math.max(getWidth()/(float)background.getWidth(),getHeight()/(float)background.getHeight());float w=background.getWidth()*scale,h=background.getHeight()*scale;RectF dst=new RectF((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);c.drawBitmap(background,src,dst,p);} c.drawColor(0x8c061726); if(page==0)drawProfile(c); else if(page==1)drawHome(c); else drawSettings(c); }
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
        void drawProfile(Canvas c){
            center(c,"Selamat datang!",getWidth()/2,80,30,false); center(c,"Siapa yang menggunakan pengontrol ini?",getWidth()/2,122,21,false);
            float cy=getHeight()/2-10; round(c,getWidth()/2-180,cy-80,getWidth()/2-30,cy+70,80,0x553e6174); center(c,"+",getWidth()/2-105,cy+25,56,true); center(c,"Pengguna Baru",getWidth()/2-105,cy+115,19,false);
            round(c,getWidth()/2+5,cy-105,getWidth()/2+195,cy+85,95,0x664c7b89); stroke.setColor(0xff73b9cf);c.drawCircle(getWidth()/2+100,cy-10,92,stroke);
            center(c,profile.isEmpty()?"akbar":profile,getWidth()/2+100,cy+125,23,false);
            txt(c,"◉  PS5 LAUNCHER",32,getHeight()-34,16,true);
        }
        void drawHome(Canvas c){
            txt(c,"◉  PLAYSTATION",32,48,18,true); txt(c,profile.isEmpty()?"akbar":profile,getWidth()-150,48,16,true);
            txt(c,"HOME",32,112,34,true); txt(c,"Selamat datang kembali",32,145,16,false);
            float left=32,top=185,w=Math.min(240,getWidth()/4f),gap=18;
            int count=Math.min(apps.size(),6); for(int i=0;i<count;i++){float x=left+i*(w+gap);boolean focus=i==selected;round(c,x,top,x+w,top+150,18,focus?0xff267fc7:0xcc153a58);if(focus){stroke.setColor(0xffaee7ff);c.drawRoundRect(x,top,x+w,top+150,18,18,stroke);} ResolveInfo r=apps.get(i);String name=r.loadLabel(getPackageManager()).toString();center(c,name,x+w/2,top+100,15,true);center(c,"▣",x+w/2,top+62,42,true);}
            for(int i=0;i<tabs.length;i++){float x=45+i*125;txt(c,tabs[i],x,getHeight()-92,16,i==0);if(i==3){} }
            drawStick(c); drawButtons(c);
        }
        void drawSettings(Canvas c){txt(c,"SETTINGS",32,72,30,true);txt(c,"Launcher default",32,135,20,true);txt(c,"Pilih launcher Android dari pengaturan sistem",32,166,15,false);round(c,32,190,360,245,18,0xff176bc1);center(c,"Pilih launcher default",196,225,16,true);round(c,32,270,360,325,18,0xff176bc1);center(c,"Ganti video background",196,305,16,true);txt(c,"Virtual stick",32,365,20,true);txt(c,"Stick dan tombol aksi selalu aktif",32,395,15,false);round(c,32,430,360,485,18,0xff176bc1);center(c,"Kembali ke Home",196,465,16,true);}
        void drawStick(Canvas c){float bx=105,by=getHeight()-145;round(c,bx-75,by-75,bx+75,by+75,80,0x665b7890);p.setColor(0xffbdd9e5);c.drawCircle(bx+(dragging?stickX:0),by+(dragging?stickY:0),34,p);}
        void drawButtons(Canvas c){float bx=getWidth()-210,by=getHeight()-125;String[] b={"△","○","×","□"};for(int i=0;i<4;i++){float x=bx+(i%2)*75,y=by+(i/2)*75;p.setColor(i==0?0xff86b7d2:0xff547d99);c.drawCircle(x,y,27,p);center(c,b[i],x,y+8,23,true);}}
        @Override public boolean onTouchEvent(android.view.MotionEvent e){float x=e.getX(),y=e.getY();if(e.getAction()==MotionEvent.ACTION_DOWN){
                if(page==0){if(x>getWidth()/2-220&&x<getWidth()/2-5){profileDialog();return true;}if(x>getWidth()/2-10){page=1;invalidate();sound("home");return true;}}
                if(page==1){float by=getHeight()-145;if(Math.hypot(x-105,y-by)<90){dragging=true;stickX=Math.max(-35,Math.min(35,x-105));stickY=Math.max(-35,Math.min(35,y-by));invalidate();return true;}float bx=getWidth()-210;for(int b=0;b<4;b++){float cx=bx+(b%2)*75,cy=by+(b/2)*75;if(Math.hypot(x-cx,y-cy)<38){if(b==0){page=2;sound("enter");}else if(b==1){page=1;sound("home");}else if(b==2){openSelected();}else{selected=(selected+1)%Math.max(1,Math.min(6,apps.size()));sound("focus");}invalidate();return true;}}if(y>getHeight()-120&&x>20&&x<500){if(x>390){page=2;invalidate();sound("enter");return true;}}
                    if(y>180&&y<360){int i=(int)((x-32)/258);if(i>=0&&i<apps.size()&&i<6){selected=i;invalidate();sound("focus");if(e.getEventTime()-e.getDownTime()>250)openSelected();return true;}}
                } else if(page==2){if(y>180&&y<260){chooseLauncher();return true;}if(y>265&&y<340){chooseBackground();return true;}if(y>420&&y<510){page=1;invalidate();sound("home");return true;}}
            } else if(e.getAction()==MotionEvent.ACTION_MOVE&&dragging){stickX=Math.max(-35,Math.min(35,x-105));stickY=Math.max(-35,Math.min(35,y-(getHeight()-145)));invalidate();return true;
            } else if(e.getAction()==MotionEvent.ACTION_UP&&dragging){dragging=false;if(Math.abs(stickX)>18){selected=Math.max(0,Math.min(5,selected+(stickX>0?1:-1)));sound("focus");}if(Math.abs(stickY)>18){selected=Math.max(0,Math.min(5,selected+(stickY>0?1:-1)));sound("focus");}stickX=stickY=0;invalidate();return true;}return true; }
        void openSelected(){if(selected<apps.size()){Intent i=getPackageManager().getLaunchIntentForPackage(apps.get(selected).activityInfo.packageName);if(i!=null){sound("enter");startActivity(i);}}}
    }
}
