package local.tabletshare.lyra;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.Surface;
import local.tabletshare.account.*;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static local.tabletshare.lyra.LyraProtocol.*;

/** Account-authenticated networking, cast control and encrypted video lifetime. */
public final class DesktopSession implements AutoCloseable {
 public interface Listener {void status(String text);void size(int width,int height);void ready();void ended(String reason);
  default void apps(java.util.List<DesktopApps.App> apps,boolean recent){}
  default void appScreen(int id,String app,String name,int width,int height){} default void appReady(int id){} default void appClosed(int id,String reason){}
  default void notice(String text){}
  default void appOpenFailed(String app,String reason){}
  default void appIcon(String app,byte[] icon){}
 }
 private final Context context;private final LanDiscovery.Target target;private volatile Surface surface;private final Listener listener;
 private final ExecutorService connections=Executors.newFixedThreadPool(2),media=Executors.newSingleThreadExecutor();
 private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
 private final AtomicBoolean closed=new AtomicBoolean(),castStarted=new AtomicBoolean(),videoStarted=new AtomicBoolean();
 private final LyraDesktopProtocol.Decoder decoder=new LyraDesktopProtocol.Decoder();
 private volatile LyraChannel network,cast;private volatile DesktopVideo video;
 private volatile boolean inputReady;
 private volatile String diagnosticState="created",diagnosticMessage="none";
 private final java.util.concurrent.atomic.AtomicLong messageIds=new java.util.concurrent.atomic.AtomicLong(new java.security.SecureRandom().nextLong());
 private volatile int screenId=-1;private volatile ScheduledFuture<?> screenTimeout;
 private final ConcurrentHashMap<Integer,AppScreen> appScreens=new ConcurrentHashMap<>();
 private volatile String openingApp;private ScheduledFuture<?> appTimeout;private volatile long searchId;private volatile int phoneScreenLimit;
 private final Set<String> cancelledApps=ConcurrentHashMap.newKeySet();
 private static final class AppScreen {final int id,width,height,port;final String app;final byte[] material;volatile DesktopVideo video;volatile Surface surface;volatile boolean ready,closed,attached;AppScreen(int id,int w,int h,int port,byte[] key,String app){this.id=id;this.width=w;this.height=h;this.port=port;this.app=app;material=key.clone();}}
 public DesktopSession(Context context,LanDiscovery.Target target,Surface surface,Listener listener){this.context=context.getApplicationContext();this.target=target;this.surface=surface;this.listener=listener;}
 private void state(String text){if(!closed.get()){diagnosticState=text;android.util.Log.i("TabletDesktop",text);listener.status(text);}}
 private synchronized void connectTask(Runnable task){if(!closed.get())connections.execute(task);}
 public void start(){connectTask(()->{
  try{
   MiCredential credential=new CredentialStore(context).load();if(credential==null)throw new IOException("请先登录小米账号");
   PairingIdentity identity=new PairingIdentity(context,credential,target.id);
   byte[] sign=context.getPackageManager().getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES).signingInfo.getApkContentsSigners()[0].toByteArray();
   StringBuilder digest=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(sign))digest.append(String.format(Locale.ROOT,"%02X",b&255));
   byte[] appIdentity=channelUserInfo(context.getPackageName(),digest.toString());
   network=new LyraChannel("00150323",new byte[0],new LyraChannel.Listener(){
    public void state(String text){DesktopSession.this.state(text);}
    public void opened(){try{network.send(LyraNetworking.announce(identity.installationId,credential.userId,Build.MODEL,Build.MODEL,identity));}catch(Exception e){fail(e);}}
    public void received(byte[] data){if(LyraNetworking.syncAccepted(data)&&castStarted.compareAndSet(false,true))connectTask(()->connectCast(identity,appIdentity));}
   },new LyraAccountAuth(identity),identity.discoveryId,Build.MODEL);
   if(!closed.get())network.run(target.address,target.port);
   if(!closed.get())end("设备上线连接已断开，请重连");
  }catch(Exception e){fail(e);}
 });}
 private void connectCast(PairingIdentity identity,byte[] appIdentity){try{
  cast=new LyraChannel("com.xiaomi.mirror:cast",appIdentity,new LyraChannel.Listener(){
   public void state(String text){DesktopSession.this.state(text);}
   public void opened(){try{
    cast.send(LyraDesktopProtocol.handshake(Build.MODEL,identity.discoveryId,Build.PRODUCT,Build.VERSION.RELEASE));
    cast.send(LyraDesktopProtocol.openDesktop(1));state("请在手机上允许妙享桌面连接");
    screenTimeout=timer.schedule(()->end("未收到手机画面，请确认手机授权后重连"),45,TimeUnit.SECONDS);
    timer.scheduleAtFixedRate(()->{try{if(!closed.get())cast.send(LyraDesktopProtocol.frame(0,new byte[0]));}catch(Exception e){fail(e);}},5,5,TimeUnit.SECONDS);
   }catch(Exception e){fail(e);}}
   public void received(byte[] data)throws Exception{decoder.accept(data,DesktopSession.this::message);}
  },new LyraAccountAuth(identity),identity.discoveryId,Build.MODEL);
  if(!closed.get())cast.run(target.address,target.port);
  if(!closed.get())end("手机已关闭桌面连接");
 }catch(Exception e){fail(e);}}
 private static int value(Map<Integer,Object> f,int tag,int fallback){Object v=f.get(tag);return v instanceof Long?((Long)v).intValue():fallback;}
 private void message(int type,byte[] data)throws Exception{
  if(closed.get())return;
  if(type==5||type==56||type==12){Map<Integer,Object> summary=fields(data);diagnosticMessage="type="+type+" id="+value(summary,2,0)+" kind="+value(summary,3,0)+" port="+value(summary,5,0)+" size="+value(summary,6,0)+"x"+value(summary,7,0);}
  if(type==20){Map<Integer,Object> response=fields(data);if(response.get(1) instanceof Long&&((Long)response.get(1))==searchId)listener.apps(DesktopApps.searchResult(data),false);return;}
  if(type==72){listener.apps(DesktopApps.recent(data),true);return;}
  if(type==12){Map<Integer,Object> f=fields(data);if(value(f,3,-1)==12&&value(f,12,0)!=0)failOpening("手机暂时无法打开此应用（"+value(f,12,0)+"）");return;}
  if(type==5){Map<Integer,Object> f=fields(data);int id=value(f,2,0);if(value(f,3,0)==3&&id!=screenId){closeAppScreen(id,"手机已关闭此应用窗口");return;}}
  String interruption=DesktopRemoteState.interruption(type,data,screenId);if(interruption!=null){end(interruption);return;}
  if(type==56){int permission=value(fields(data),3,0);if(permission==1000)state("等待手机确认授权…");else if(permission==0||permission==2)state("手机已允许，正在准备画面…");else end("手机授权未完成，请在手机解锁后重连");return;}
  if(type!=5)return;
  Map<Integer,Object> f=fields(data);int configuration=value(f,3,0);
  if(configuration==7){phoneScreenLimit=Math.max(0,value(f,12,0));failOpening("手机的同时开启数量已达上限"+(phoneScreenLimit>0?"（共 "+phoneScreenLimit+" 个屏幕，含手机桌面）":"")+"，请先关闭一个应用窗口");return;}
  if(configuration==11||configuration==14){failOpening(configuration==14?"手机未安装此应用":"手机暂时无法在独立窗口中打开此应用");return;}
  android.util.Log.i("TabletDesktop","SCREEN_CONFIG kind="+configuration+" id="+idForLog(f)+" port="+value(f,5,0)+" size="+value(f,6,0)+"x"+value(f,7,0));
  int width=value(f,6,0),height=value(f,7,0),port=value(f,5,0);
  int incomingId=value(f,2,0);
  if(screenId>=0&&incomingId!=screenId){
   if(appScreens.containsKey(incomingId))return;
   if(port<=0||port>65535||width<=0||height<=0||width>16384||height>16384)return;
   Object material=f.get(26);if(!(material instanceof byte[])||((byte[])material).length<32){failOpening("手机未返回应用窗口的视频参数");return;}
   String app=DesktopApps.string(f,11);if(!DesktopApps.validId(app))app=openingApp;String name=DesktopApps.string(f,15);clearOpening();
   if(!DesktopApps.validId(app)||cancelledApps.contains(app)){cast.send(LyraDesktopProtocol.destroyDesktop(messageIds.incrementAndGet(),incomingId));return;}
   Object icon=f.get(16);if(icon instanceof byte[]&&((byte[])icon).length>0&&((byte[])icon).length<=65536)listener.appIcon(app,((byte[])icon).clone());
   AppScreen item=new AppScreen(incomingId,width,height,port,(byte[])material,app);appScreens.put(incomingId,item);listener.appScreen(incomingId,app,name,width,height);return;
  }
  if(width>0&&height>0&&width<=16384&&height<=16384)listener.size(width,height);
  if(port<=0||port>65535||width<=0||height<=0||width>16384||height>16384)return;
  if(!videoStarted.compareAndSet(false,true))return;
  screenId=value(f,2,0);
  Object material=f.get(26);if(!(material instanceof byte[])||((byte[])material).length<32)throw new IOException("手机未返回加密视频参数，请重连");
  byte[] key=((byte[])material).clone();
  state("已取得屏幕配置，正在连接加密视频…");
  synchronized(this){if(closed.get()){Arrays.fill(key,(byte)0);return;}media.execute(()->{try{
   if(closed.get())return;
   video=new DesktopVideo(new DesktopVideo.Listener(){
    public void connected(){state("视频连接已建立，等待首帧…");}
    public void firstFrame(){if(screenTimeout!=null)screenTimeout.cancel(false);if(!closed.get()){inputReady=true;state("已连接，可点击、滑动或长按手机画面");listener.ready();}}
    public void disconnected(){remoteDisconnected();}
    public void error(String text){end(text);}
   });
   if(!closed.get())video.start(target.address.getHostAddress(),port,width,height,key,surface);
  }catch(Exception|LinkageError e){fail(e);}finally{Arrays.fill(key,(byte)0);}});}
 }
 public boolean touch(int action,int[] ids,int[] x,int[] y,float xPrecision,float yPrecision){
  return touch(screenId,action,ids,x,y,xPrecision,yPrecision);
 }
 public boolean ready(int id){if(closed.get())return false;if(id==screenId)return inputReady;AppScreen item=appScreens.get(id);return item!=null&&item.ready&&!item.closed;}
 public int mainScreen(){return screenId;}
 public boolean isClosed(){return closed.get();}
 public int appCount(){return appScreens.size();}
 public boolean opening(){return openingApp!=null;}
 public boolean opening(String app){return app.equals(openingApp);}
 public int phoneScreenLimit(){return phoneScreenLimit;}
 public int screenForApp(String app){for(AppScreen screen:appScreens.values())if(!screen.closed&&screen.app.equals(app))return screen.id;return -1;}
 public synchronized void mainSurface(Surface next){surface=next;if(video!=null&&!closed.get())try{video.surface(next);}catch(IOException e){end(e.getMessage());}}
 public boolean touch(int id,int action,int[] ids,int[] x,int[] y,float xPrecision,float yPrecision){
  LyraChannel channel=cast;if(!ready(id)||id<0||channel==null)return false;
  try{channel.send(LyraDesktopProtocol.fingers(messageIds.incrementAndGet(),id,action,ids,x,y,xPrecision,yPrecision));return true;}catch(IOException e){fail(e);return false;}
 }
 public boolean keyPair(int id,int code,int meta){if(!ready(id))return false;try{cast.sendPair(LyraDesktopProtocol.keyboard(messageIds.incrementAndGet(),id,code,meta,true),LyraDesktopProtocol.keyboard(messageIds.incrementAndGet(),id,code,meta,false));return true;}catch(IOException e){fail(e);return false;}}
 public void requestApps(String keyword){if(closed.get()||cast==null||!inputReady)return;try{searchId=messageIds.incrementAndGet();cast.send(LyraDesktopProtocol.searchApps(searchId,keyword==null||keyword.trim().isEmpty()?"*":keyword.trim()));cast.send(LyraDesktopProtocol.recentApps());}catch(IOException e){fail(e);}}
 public void requestAllApps(){requestApps("*");}
 public void requestRecentApps(){if(closed.get()||cast==null||!inputReady)return;try{cast.send(LyraDesktopProtocol.recentApps());}catch(IOException e){fail(e);}}
 public synchronized boolean openApp(String app,int from){if(closed.get()||!inputReady||cast==null)return false;if(openingApp!=null){listener.notice("正在等待手机打开应用，请稍候");return false;}
  try{cancelledApps.remove(app);openingApp=app;cast.send(LyraDesktopProtocol.appWindow(app,from));appTimeout=timer.schedule(()->failOpening("手机未返回应用窗口，请确认手机授权及应用支持情况"),20000,TimeUnit.MILLISECONDS);return true;}catch(IOException|IllegalArgumentException e){failOpening("应用窗口请求未发送，请重新连接后重试");return false;}
 }
 private synchronized void failOpening(String reason){String app=openingApp;if(app!=null)cancelledApps.add(app);clearOpening();if(app!=null)listener.appOpenFailed(app,reason);listener.notice(reason);}
 public synchronized void cancelAppOpen(String app){cancelledApps.add(app);if(app.equals(openingApp))clearOpening();}
 private synchronized void clearOpening(){openingApp=null;if(appTimeout!=null){appTimeout.cancel(false);appTimeout=null;}}
 private static int idForLog(Map<Integer,Object> fields){return value(fields,2,0);}
 public synchronized void attachAppScreen(int id,Surface surface){AppScreen item=appScreens.get(id);if(closed.get()||item==null||item.closed)return;item.surface=surface;if(item.video!=null){try{item.video.surface(surface);}catch(IOException e){closeAppScreen(id,e.getMessage());}return;}if(item.attached)return;item.attached=true;
  media.execute(()->{try{if(closed.get()||item.closed)return;item.video=new DesktopVideo(new DesktopVideo.Listener(){public void connected(){}public void firstFrame(){if(!closed.get()&&!item.closed){item.ready=true;listener.appReady(id);}}public void disconnected(){closeAppScreen(id,"应用视频连接已结束");}public void error(String text){closeAppScreen(id,text);}});synchronized(DesktopSession.this){if(!closed.get()&&!item.closed)item.video.start(target.address.getHostAddress(),item.port,item.width,item.height,item.material,item.surface);}}catch(Exception|LinkageError e){closeAppScreen(id,"应用画面启动失败，请重试");}finally{Arrays.fill(item.material,(byte)0);}});
 }
 public synchronized void closeAppScreen(int id,String reason){AppScreen item=appScreens.remove(id);if(item==null)return;item.closed=true;item.ready=false;Arrays.fill(item.material,(byte)0);if(!closed.get()){try{cast.send(LyraDesktopProtocol.destroyDesktop(messageIds.incrementAndGet(),id));}catch(IOException ignored){}media.execute(()->{if(item.video!=null)item.video.close();});}listener.appClosed(id,reason);}
 public void navigate(boolean home){
  LyraChannel channel=cast;if(closed.get()||!inputReady||screenId<0||channel==null)return;
  try{channel.sendPair(LyraDesktopProtocol.navigation(screenId,home,true),LyraDesktopProtocol.navigation(screenId,home,false));}catch(IOException e){fail(e);}
 }
 private synchronized void remoteDisconnected(){
  if(closed.get())return;inputReady=false;
  // Control status can follow RTSP teardown; give its precise reason priority.
  timer.schedule(()->end("手机视频连接已中断，点击手机可重新连接"),350,TimeUnit.MILLISECONDS);
 }
 private void fail(Throwable error){if(closed.get())return;String message=error.getMessage();String safe=error instanceof IOException&&message!=null&&message.matches("[\\p{IsHan}\\p{Punct}\\p{N}\\s（）…]+")?message:"桌面连接失败（"+error.getClass().getSimpleName()+"）";end(safe);}
 private void end(String reason){if(!shutdown())return;android.util.Log.i("TabletDesktop",reason);listener.ended(reason);}
 @Override public void close(){shutdown();}
 private synchronized boolean shutdown(){
  if(!closed.compareAndSet(false,true))return false;
  inputReady=false;
  timer.shutdownNow();if(network!=null)network.close();
  java.util.List<AppScreen> closing=new ArrayList<>(appScreens.values());appScreens.clear();for(AppScreen item:closing){item.closed=true;item.ready=false;Arrays.fill(item.material,(byte)0);if(cast!=null)try{cast.send(LyraDesktopProtocol.destroyDesktop(messageIds.incrementAndGet(),item.id));}catch(IOException ignored){}}
  if(cast!=null){if(screenId>=0)cast.closeGracefully(LyraDesktopProtocol.destroyDesktop(1,screenId));else cast.close();}
  connections.shutdown();
  media.execute(()->{for(AppScreen item:closing)if(item.video!=null)item.video.close();if(video!=null)video.close();});media.shutdown();
  return true;
 }
}
