package local.tabletshare.lyra;

import java.nio.*;
import java.util.*;
import static local.tabletshare.lyra.LyraProtocol.*;

/** Original Mirror control envelope. Payload bytes are never written to logs. */
public final class LyraDesktopProtocol {
 private LyraDesktopProtocol(){}
 public static byte[] frame(int type,byte[] data){return ByteBuffer.allocate(data.length+5).order(ByteOrder.LITTLE_ENDIAN).put((byte)type).putInt(data.length).put(data).array();}
 public static byte[] handshake(String name,String id,String product,String version){return frame(1,concat(number(1,1),number(2,1),number(3,1),text(4,"Android"),number(6,8),text(7,name),text(9,id),text(11,product),text(16,version)));}
 public static byte[] openDesktop(long session){return frame(12,concat(number(1,session),number(3,4)));}
 public static byte[] keyboard(long session,int screen,int code,int meta,boolean down){
  if(screen<0||code<0||code>400)throw new IllegalArgumentException("Invalid key");
  return frame(4,concat(number(1,session),number(2,screen),bytes(3,concat(number(1,code),number(2,meta),number(3,down?1:0))),number(5,1)));
 }
 public static byte[] searchApps(long session,String keyword){return frame(19,concat(number(1,session),text(2,keyword)));}
 public static byte[] recentApps(){return frame(72,number(2,1));}
 public static byte[] appWindow(String app,int from){
  if(!DesktopApps.validId(app)||from<0||from>19)throw new IllegalArgumentException("Invalid app window");
  // Mac 4.0.4 openMirrorScrren: PARALLEL_SCREEN. OPEN, orientation, size,
  // density and initial screenId use protobuf defaults; the phone allocates them.
  return frame(62,concat(number(1,1),text(4,app),from==0?new byte[0]:number(9,from)));
 }
 public static byte[] destroyDesktop(long session,int screen){return frame(12,concat(number(1,session),number(2,screen),number(3,5)));}
 /** Original Android SinkView sends FingerMessage (34), retaining Android action/index. */
 public static byte[] fingers(long session,int screen,int action,int[] ids,int[] x,int[] y,float xPrecision,float yPrecision){
  int masked=action&255,index=(action>>8)&255,count=ids.length;
  if(screen<0||count<1||count>32||x.length!=count||y.length!=count||action<0||action>65535||index>=count||
   (masked!=0&&masked!=1&&masked!=2&&masked!=3&&masked!=5&&masked!=6)||
   ((masked==0||masked==1)&&count!=1)||((masked==5||masked==6)&&count<2)||
   !Float.isFinite(xPrecision)||!Float.isFinite(yPrecision)||xPrecision<=0||yPrecision<=0)throw new IllegalArgumentException("Invalid touch event");
  java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
  byte[] header=concat(number(1,session),number(2,screen),number(3,action));out.write(header,0,header.length);int seen=0;
  for(int i=0;i<count;i++){
   if(ids[i]<0||ids[i]>31||(seen&(1<<ids[i]))!=0||x[i]<0||y[i]<0)throw new IllegalArgumentException("Invalid touch point");seen|=1<<ids[i];
   byte[] coord=bytes(4,concat(number(1,x[i]),number(2,y[i]),number(3,ids[i])));out.write(coord,0,coord.length);
  }
  byte[] tail=ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).put((byte)45).putFloat(xPrecision).put((byte)53).putFloat(yPrecision).array();out.write(tail,0,tail.length);
  byte[] size=number(7,count);out.write(size,0,size.length);return frame(34,out.toByteArray());
 }
 /** Lyra's original decodeMsg consumes one application frame per packet. */
 public static byte[] navigation(int screen,boolean home,boolean down){
  if(screen<0)throw new IllegalArgumentException("Invalid screen");
  return frame(9,concat(number(1,screen),number(2,down?1:0),number(3,home?0:1)));
 }
 public static int mapCoordinate(float point,int viewExtent,int remoteExtent){
  if(viewExtent<=0||remoteExtent<=0||Float.isNaN(point)||Float.isInfinite(point))throw new IllegalArgumentException("Invalid display size");
  return Math.max(0,Math.min(remoteExtent-1,(int)(point*remoteExtent/viewExtent)));
 }
 public interface Receiver {void message(int type,byte[] data)throws Exception;}
 /** Proxy packets and application messages need not share boundaries. */
 public static final class Decoder {
  private byte[] pending=new byte[0];
  public void accept(byte[] part,Receiver receiver)throws Exception{
   if(part.length+pending.length>1048581)throw new java.io.IOException("桌面消息缓存超限");
   byte[] all=concat(pending,part);int at=0;
   while(all.length-at>=5){int length=ByteBuffer.wrap(all,at+1,4).order(ByteOrder.LITTLE_ENDIAN).getInt();
    if(length<0||length>1048576)throw new java.io.IOException("桌面消息长度无效");
    if(all.length-at<5+length)break;
    receiver.message(all[at]&255,Arrays.copyOfRange(all,at+5,at+5+length));at+=5+length;
   }pending=Arrays.copyOfRange(all,at,all.length);
  }
 }
 public static String describe(byte[] message){
  if(message.length<5)return "truncated";
  ByteBuffer in=ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN);int type=in.get()&255,len=in.getInt();
  StringBuilder s=new StringBuilder("type=").append(type).append(" length=").append(len);
  if(len!=in.remaining())return s.append(" incomplete").toString();
  if(type==1||type==5||type==12||type==55||type==56||type==64){Map<Integer,Object> f=fields(Arrays.copyOfRange(message,5,message.length));for(Map.Entry<Integer,Object> e:new TreeMap<>(f).entrySet())s.append(" f").append(e.getKey()).append('=').append(e.getValue() instanceof byte[]?"bytes["+((byte[])e.getValue()).length+"]":e.getValue());}
  return s.toString();
 }
}
