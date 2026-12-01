package local.tabletshare;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import local.tabletshare.lyra.*;
import java.util.*;

/** A full-height surface with explicit phone selection and connection state. */
public final class DesktopActivity extends androidx.activity.ComponentActivity implements SurfaceHolder.Callback {
 private final Handler main=new Handler(Looper.getMainLooper());
 private final Set<String> seen=new HashSet<>();
 private LanDiscovery discovery;private DesktopSession session;private LanDiscovery.Target selected;
 private local.tabletshare.ui.DesktopChrome chrome;
 private PhoneWindowBar windowBar;private DesktopConnectionService owner;private boolean bound;
 private PinnedPhoneApps.Pin launchPin;private boolean pinLaunched;private PhoneAppsDialog appChooser;
 private boolean appOnly;private String requestedApp;
 private boolean isAppTrial(){return getIntent().getBooleanExtra("tryApp",false);}
 private final Runnable trialChanged=()->{if(this.destroyed||owner==null||!isAppTrial())return;PhoneAppTrial.State state=owner.appTrial().getState();if(!java.util.Objects.equals(requestedApp,state.getApp()))return;if(state.getPhase()==PhoneAppTrial.Phase.Saved||state.getPhase()==PhoneAppTrial.Phase.Failed||state.getPhase()==PhoneAppTrial.Phase.Cancelled)finish();};
 private boolean inputReady;private MotionEvent lastTouch;
 private boolean overlayPermissionPending,overlayPermissionAsked;
 private long touchStart;private int touchMoves,touchHistory;private float touchOriginX,touchOriginY,touchDistance;
 private FrameLayout display;private SurfaceView surface;private View cover;private boolean ready,destroyed;private int width=1200,height=2608,round;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);Ui.window(this);try{local.tabletshare.account.MiCredential credential=new local.tabletshare.account.CredentialStore(this).load();if(credential==null||!local.tabletshare.account.DeviceCertificates.hasValidCertificate(this,credential)){startActivity(new Intent(this,MirrorActivity.class).putExtra("openDesktop",true).putExtra("pin",getIntent().getStringExtra("pin")).putExtra("showApps",getIntent().getBooleanExtra("showApps",false)).putExtra("launchApp",getIntent().getStringExtra("launchApp")).putExtra("launchName",getIntent().getStringExtra("launchName")).putExtra("tryApp",isAppTrial()));finish();return;}}catch(Exception e){startActivity(new Intent(this,MirrorActivity.class).putExtra("openDesktop",true).putExtra("showApps",getIntent().getBooleanExtra("showApps",false)).putExtra("launchApp",getIntent().getStringExtra("launchApp")).putExtra("launchName",getIntent().getStringExtra("launchName")).putExtra("tryApp",isAppTrial()));finish();return;}getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);launchPin=new PinnedPhoneApps(this).get(getIntent().getStringExtra("pin"));
  requestedApp=getIntent().getStringExtra("launchApp");if(requestedApp==null&&launchPin!=null)requestedApp=launchPin.app;appOnly=requestedApp!=null;
  windowBar=new PhoneWindowBar(this);
  display=new FrameLayout(this);display.setBackgroundColor(0xff111111);
  surface=new SurfaceView(this);surface.setContentDescription("手机桌面画面");display.addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));surface.getHolder().addCallback(this);surface.setOnTouchListener((v,event)->touch(event));
  cover=new View(this);cover.setBackgroundColor(0xff111111);cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);display.addView(cover,new FrameLayout.LayoutParams(-1,-1));
  display.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
  chrome=new local.tabletshare.ui.DesktopChrome(this,display,windowBar);
  if(appOnly){String name=getIntent().getStringExtra("launchName");if(name==null)name=requestedApp;for(local.tabletshare.lyra.DesktopApps.App app:PhoneAppEntries.INSTANCE.apps(this))if(app.id.equals(requestedApp))name=app.name;chrome.setApplication(name);}
  chrome.onDisconnect=()->stop("已断开，可重新选择手机");chrome.onSearch=()->search();chrome.onApps=()->showApps();
  chrome.onFloating=()->showFloating(true);chrome.onPhoneRecent=()->{releasePointer();if(session!=null)session.keyPair(session.mainScreen(),KeyEvent.KEYCODE_APP_SWITCH,0);};
  chrome.onPhoneBack=()->{releasePointer();if(session!=null)session.navigate(false);};chrome.onPhoneHome=()->{releasePointer();if(session!=null)session.navigate(true);};
  setContentView(chrome.view());discovery=new LanDiscovery(this);chrome.setStatus("正在准备连接…");bound=bindService(new Intent(this,DesktopConnectionService.class),binding,BIND_AUTO_CREATE);
 }
 private void search(){if(session!=null)return;seen.clear();chrome.clearTargets();selected=null;chrome.setSearching(true);chrome.setStatus("正在搜索附近的手机…");
  discovery.start(new LanDiscovery.Listener(){public void status(String text){if(destroyed||session!=null)return;chrome.setStatus(text);chrome.setSearching(text.startsWith("正在"));}
   public void found(LanDiscovery.Target target){if(destroyed||session!=null||!seen.add(target.id))return;
    chrome.addTarget(target,()->{selected=target;connect();});
    // This activity is non-exported; diagnostic instrumentation can select its test phone.
    if(((launchPin!=null&&launchPin.phone.equals(target.id))||getIntent().getBooleanExtra("diagnosticAutoConnect",false))&&selected==null){selected=target;connect();}
   }});
 }
 private void connect(){if(!ready||selected==null||session!=null||destroyed)return;discovery.stop();final int token=++round;
  if(!overlayPermissionAsked&&!android.provider.Settings.canDrawOverlays(this)){requestOverlayPermission();return;}
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  chrome.setStatus("正在连接手机…");chrome.setConnected(true);
  if(owner==null)return;startForegroundService(new Intent(this,DesktopConnectionService.class));session=appOnly?owner.connectApp(selected):owner.connect(selected,surface.getHolder().getSurface());
 }
 private final ServiceConnection binding=new ServiceConnection(){
  public void onServiceConnected(ComponentName name,IBinder binder){if(destroyed)return;owner=((DesktopConnectionService.LocalBinder)binder).owner();session=owner.session();if(session!=null){selected=owner.target();if(!appOnly)owner.ownMain();chrome.setConnected(true);chrome.setFloating(owner.isFloating());if(ready&&!appOnly&&!owner.isFloating())owner.attach(session.mainScreen(),surface.getHolder().getSurface());}owner.appTrial().observe(trialChanged);owner.observe(events);windowBar.bind(owner);if(session==null)search();}
  public void onServiceDisconnected(ComponentName name){owner=null;reset("妙享桌面服务已停止，请重新连接");}
 };
 private final DesktopSession.Listener events=new DesktopSession.Listener(){
  public void status(String text){if(!destroyed)chrome.setStatus(text);}
  public void size(int w,int h){if(!destroyed&&(width!=w||height!=h)){releasePointer();width=w;height=h;fit();if(inputReady&&!appOnly)showFloating(false);}}
  public void ready(){if(destroyed||session==null)return;if(appOnly&&!android.provider.Settings.canDrawOverlays(DesktopActivity.this)){if(!overlayPermissionAsked)requestOverlayPermission();return;}cover.setVisibility(View.GONE);inputReady=true;chrome.setControlReady(true);surface.requestFocus();if(!appOnly)showFloating(false);if(getIntent().getBooleanExtra("showApps",false)){getIntent().removeExtra("showApps");showApps();}String launchApp=getIntent().getStringExtra("launchApp");if(PhoneAppEntries.supports(launchApp)){getIntent().removeExtra("launchApp");if(isAppTrial())owner.appTrial().ready();else if(!owner.openApp(launchApp,8))Toast.makeText(DesktopActivity.this,"应用暂未打开，请稍后重试。",Toast.LENGTH_SHORT).show();}if(launchPin!=null&&!pinLaunched&&selected!=null&&selected.id.equals(launchPin.phone)){pinLaunched=true;owner.openApp(launchPin.app,9);}finishAppConnectionIfReady();}
  public void appReady(int id){finishAppConnectionIfReady();}
  public void ended(String reason){if(!destroyed)reset(reason);}
  public void notice(String text){if(!destroyed&&!isAppTrial()&&hasWindowFocus())Toast.makeText(DesktopActivity.this,text,Toast.LENGTH_LONG).show();}
 };
 private void finishAppConnectionIfReady(){if(isAppTrial()){trialChanged.run();return;}if(!appOnly||owner==null||session==null||requestedApp==null)return;int id=session.screenForApp(requestedApp);if(id>=0&&session.ready(id)&&owner.isAppFloating(id))finish();}
 private boolean touch(MotionEvent event){
  if(!inputReady||session==null||surface.getWidth()<=0||surface.getHeight()<=0)return false;
  int action=event.getActionMasked();
  if(action!=MotionEvent.ACTION_DOWN&&action!=MotionEvent.ACTION_MOVE&&action!=MotionEvent.ACTION_UP&&action!=MotionEvent.ACTION_CANCEL&&action!=MotionEvent.ACTION_POINTER_DOWN&&action!=MotionEvent.ACTION_POINTER_UP)return false;
  if(action==MotionEvent.ACTION_DOWN){releasePointer();surface.requestFocus();touchStart=event.getEventTime();touchMoves=0;touchHistory=0;touchDistance=0;touchOriginX=event.getX();touchOriginY=event.getY();surface.getParent().requestDisallowInterceptTouchEvent(true);}
  else if(lastTouch==null)return true;
  if(action==MotionEvent.ACTION_MOVE){touchMoves++;touchHistory+=event.getHistorySize();touchDistance=Math.max(touchDistance,(float)Math.hypot(event.getX()-touchOriginX,event.getY()-touchOriginY));}
  if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)android.util.Log.i("TabletInput","gesture end="+action+" durationMs="+(event.getEventTime()-touchStart)+" moves="+touchMoves+" history="+touchHistory+" distancePx="+Math.round(touchDistance));
  boolean sent=sendTouch(event);if(lastTouch!=null){lastTouch.recycle();lastTouch=null;}
  if(sent&&action!=MotionEvent.ACTION_UP&&action!=MotionEvent.ACTION_CANCEL){
   if(action==MotionEvent.ACTION_POINTER_UP)lastTouch=remainingTouches(event);
   else lastTouch=MotionEvent.obtainNoHistory(event);
  }else surface.getParent().requestDisallowInterceptTouchEvent(false);
  return true;
 }
 static MotionEvent remainingTouches(MotionEvent event){
  int count=event.getPointerCount()-1;MotionEvent.PointerProperties[] properties=new MotionEvent.PointerProperties[count];MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[count];
  for(int i=0,j=0;i<event.getPointerCount();i++){if(i==event.getActionIndex())continue;properties[j]=new MotionEvent.PointerProperties();coords[j]=new MotionEvent.PointerCoords();event.getPointerProperties(i,properties[j]);event.getPointerCoords(i,coords[j]);j++;}
  return MotionEvent.obtain(event.getDownTime(),event.getEventTime(),MotionEvent.ACTION_MOVE,count,properties,coords,event.getMetaState(),event.getButtonState(),event.getXPrecision(),event.getYPrecision(),event.getDeviceId(),event.getEdgeFlags(),event.getSource(),event.getFlags());
 }
 private boolean sendTouch(MotionEvent event){
  if(session==null||surface.getWidth()<=0||surface.getHeight()<=0)return false;
  int count=event.getPointerCount();int[] ids=new int[count],x=new int[count],y=new int[count];
  for(int i=0;i<count;i++){ids[i]=event.getPointerId(i);x[i]=LyraDesktopProtocol.mapCoordinate(event.getX(i),surface.getWidth(),width);y[i]=LyraDesktopProtocol.mapCoordinate(event.getY(i),surface.getHeight(),height);}
  return session.touch(event.getAction(),ids,x,y,event.getXPrecision()*width/surface.getWidth(),event.getYPrecision()*height/surface.getHeight());
 }
 private void releasePointer(){if(lastTouch==null)return;android.util.Log.i("TabletInput","gesture cancelled by page/layout lifecycle");MotionEvent cancel=lastTouch;lastTouch=null;cancel.setAction(MotionEvent.ACTION_CANCEL);try{sendTouch(cancel);}finally{cancel.recycle();surface.getParent().requestDisallowInterceptTouchEvent(false);}}
 private void fit(){int w=display.getWidth(),h=display.getHeight();if(w<=0||h<=0)return;float scale=Math.min((float)w/width,(float)h/height);FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();int nextW=Math.max(1,Math.round(width*scale)),nextH=Math.max(1,Math.round(height*scale));if(p.width!=nextW||p.height!=nextH){p.width=nextW;p.height=nextH;p.gravity=Gravity.CENTER;surface.setLayoutParams(p);}}
 private void stop(String text){if(owner!=null&&owner.session()!=null)owner.disconnect(text);else reset(text);}
 private void reset(String text){releasePointer();inputReady=false;cover.setVisibility(View.VISIBLE);chrome.setControlReady(false);round++;if(appChooser!=null)appChooser.dismiss();pinLaunched=false;session=null;if(discovery!=null)discovery.stop();chrome.setFloating(false);chrome.setConnected(false);chrome.setSearching(false);chrome.setStatus(text);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
 private void requestOverlayPermission(){overlayPermissionAsked=true;overlayPermissionPending=true;try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:"+getPackageName())));Toast.makeText(this,"允许悬浮窗后，可在其他 App 上查看手机画面",Toast.LENGTH_LONG).show();}catch(ActivityNotFoundException e){overlayPermissionPending=false;Toast.makeText(this,"请在系统设置中允许互联服务显示悬浮窗",Toast.LENGTH_LONG).show();}}
 private void showFloating(boolean userRequested){if(owner==null||session==null)return;releasePointer();if(!android.provider.Settings.canDrawOverlays(this)){if(userRequested)requestOverlayPermission();return;}if(owner.showFloating()){chrome.setFloating(true);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}else if(userRequested)Toast.makeText(this,"暂时无法打开悬浮窗，请重试",Toast.LENGTH_SHORT).show();}
 private void showApps(){if(session==null||!inputReady||owner==null)return;if(appChooser!=null)appChooser.dismiss();appChooser=new PhoneAppsDialog(this,owner);appChooser.show(()->appChooser=null);}
 public void surfaceCreated(SurfaceHolder holder){ready=true;if(owner!=null&&session!=null){if(!appOnly&&!owner.isFloating())owner.attach(session.mainScreen(),holder.getSurface());}else connect();}
 public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){}
 public void surfaceDestroyed(SurfaceHolder holder){ready=false;releasePointer();if(owner!=null&&session!=null&&!appOnly&&!owner.isFloating())owner.detach(session.mainScreen());}
 @Override protected void onResume(){super.onResume();if(overlayPermissionPending){overlayPermissionPending=false;if(session==null)connect();else if(appOnly)events.ready();else showFloating(false);}if(owner!=null&&session!=null){if(!appOnly)owner.ownMain();chrome.setFloating(owner.isFloating());if(ready&&!appOnly&&!owner.isFloating())owner.attach(session.mainScreen(),surface.getHolder().getSurface());owner.observe(events);}}
 @Override protected void onStop(){releasePointer();if(owner!=null&&session!=null&&!appOnly&&!owner.isFloating())owner.detach(session.mainScreen());if(discovery!=null)discovery.stop();super.onStop();}
 @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);launchPin=new PinnedPhoneApps(this).get(intent.getStringExtra("pin"));pinLaunched=false;requestedApp=intent.getStringExtra("launchApp");if(requestedApp==null&&launchPin!=null)requestedApp=launchPin.app;appOnly=requestedApp!=null;chrome.setApplication(appOnly?requestedApp:null);if(owner!=null&&session!=null&&inputReady)events.ready();}
 @Override protected void onDestroy(){destroyed=true;if(windowBar!=null)windowBar.unbind();if(appChooser!=null)appChooser.dismiss();if(discovery!=null)discovery.stop();if(owner!=null){owner.appTrial().forget(trialChanged);if(isAppTrial()&&isFinishing()&&!isChangingConfigurations())owner.appTrial().cancel();owner.forget(events);if(appOnly)owner.releaseConnectionUi();else owner.leaveMain(isChangingConfigurations());}if(bound)unbindService(binding);main.removeCallbacksAndMessages(null);super.onDestroy();}
}
