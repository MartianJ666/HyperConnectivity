package local.tabletshare.lyra;
import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.net.InetAddress;

public final class LanDiscovery {
 public interface Listener {void status(String text);void found(Target target);}
 public static final class Target {
  public final String id,name;public final InetAddress address;public final int port;
  Target(LyraAdvertisement adv,InetAddress host){id=adv.deviceId;name=adv.deviceName.isEmpty()?id:adv.deviceName;address=host;port=adv.kcpPort;}
 }
 private final NsdManager nsd;private final Handler main=new Handler(Looper.getMainLooper());private Round round;
 public LanDiscovery(Context context){nsd=context.getSystemService(NsdManager.class);}
 public void start(Listener listener){stop();Round next=new Round(listener);round=next;try{nsd.discoverServices("_lyra-mdns._udp",NsdManager.PROTOCOL_DNS_SD,next);}catch(RuntimeException e){next.status("局域网搜索失败："+e.getMessage());round=null;return;}main.postDelayed(()->{if(round==next){next.status(next.found==0?"未找到手机，请让两端连接同一 WLAN 并打开手机互传":"局域网搜索结束，找到 "+next.found+" 台手机");stop();}},15000);}
 public void stop(){if(round==null)return;Round old=round;round=null;old.closing=true;old.queue.clear();old.stop();}
 private final class Round implements NsdManager.DiscoveryListener {
  final Listener listener;final ArrayDeque<NsdServiceInfo> queue=new ArrayDeque<>();final HashSet<String> seen=new HashSet<>();boolean started,closing,resolving;int found;
  Round(Listener listener){this.listener=listener;}
  boolean active(){return round==this&&!closing;}
  void status(String s){if(active())listener.status(s);}
  void stop(){if(started){started=false;try{nsd.stopServiceDiscovery(this);}catch(RuntimeException ignored){}}}
  public void onDiscoveryStarted(String type){main.post(()->{started=true;if(!active())stop();else status("正在搜索同一 WLAN 的小米手机…");});}
  public void onDiscoveryStopped(String type){}
  public void onStartDiscoveryFailed(String type,int code){main.post(()->{status("局域网搜索失败："+code);if(round==this)LanDiscovery.this.stop();});}
  public void onStopDiscoveryFailed(String type,int code){}
  public void onServiceLost(NsdServiceInfo info){}
  public void onServiceFound(NsdServiceInfo info){main.post(()->{if(active()&&seen.add(info.getServiceName())){queue.add(info);resolve();}});}
  void resolve(){if(!active()||resolving||queue.isEmpty())return;resolving=true;NsdServiceInfo info=queue.remove();try{nsd.resolveService(info,new NsdManager.ResolveListener(){
   public void onResolveFailed(NsdServiceInfo service,int code){main.post(()->{resolving=false;resolve();});}
   public void onServiceResolved(NsdServiceInfo service){main.post(()->{resolving=false;if(!active())return;try{LyraAdvertisement adv=LyraAdvertisement.fromTxt(service.getAttributes().get("AppData"));if(adv.deviceId.equalsIgnoreCase(service.getServiceName())&&adv.deviceType==1&&adv.kcpPort>0&&service.getHost()!=null){found++;listener.found(new Target(adv,service.getHost()));}}catch(IllegalArgumentException ignored){}resolve();});}
  });}catch(RuntimeException e){resolving=false;main.post(this::resolve);}}
 }
}
