package local.tabletshare.lyra;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/** A bounded LAN control channel. The phone decides whether to authorize the requested service. */
public final class LyraChannel implements AutoCloseable {
 public static final class PeerClosedException extends IOException {PeerClosedException(String message){super(message);}}
 public interface Listener {
  void state(String message);
  void opened();
  void received(byte[] message) throws Exception;
 }
 private static final int CONV=0x12345678, WINDOW=128, MAX_FRAME=65535;
 private int localNetId=0x170002;
 private final String service;
 private boolean networking(){return "00150323".equals(service);}
 private final byte[] identity;
 private final Listener listener;
 private volatile DatagramSocket socket;
 private volatile boolean closed;
 private boolean synced,ready,requested;private volatile boolean opened;
 private volatile long closeDeadline;
 private int sendNext,receiveNext,remoteNetId,peerChannel;
 private long progressDeadline;
 private LyraAuth auth;
 private LyraAccountAuth accountAuth;
 private String installationId,deviceName;
 private final LinkedHashMap<Integer,Pending> pending=new LinkedHashMap<>();
 private final TreeMap<Integer,byte[]> incoming=new TreeMap<>();
 private final ByteArrayOutputStream fragments=new ByteArrayOutputStream(),frames=new ByteArrayOutputStream();
 private final ConcurrentLinkedQueue<byte[]> outgoing=new ConcurrentLinkedQueue<>();
 private static final class Pending {byte[] data;long last;int attempts;Pending(byte[] data){this.data=data;}}
 public LyraChannel(String service,byte[] identity,Listener listener){this.service=service;this.identity=identity.clone();this.listener=listener;}
 public LyraChannel(String service,byte[] identity,Listener listener,LyraAccountAuth accountAuth,String installationId,String deviceName){this(service,identity,listener);this.localNetId=(new java.security.SecureRandom().nextInt(0x3fffffff)+1)*2;this.accountAuth=Objects.requireNonNull(accountAuth);this.installationId=Objects.requireNonNull(installationId);this.deviceName=Objects.requireNonNull(deviceName);}
 private static long now(){return System.nanoTime()/1_000_000L;}
 private void check() throws IOException {if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("连接已停止");}
 private void state(String text){listener.state(text);progressDeadline=now()+20000;}
 public void run(InetAddress address,int port) throws Exception {
  check();DatagramSocket active=new DatagramSocket();socket=active;
  try {
   check();active.connect(address,port);active.setSoTimeout(networking()?80:8);state("连接手机互联服务");sendFrame(accountAuth==null?LyraProtocol.request():LyraProtocol.request(installationId,deviceName,localNetId));
   byte[] data=new byte[65507];DatagramPacket packet=new DatagramPacket(data,data.length);
   while(!closed){
    check();long time=now();if(closeDeadline!=0&&(time>=closeDeadline||(outgoing.isEmpty()&&pending.isEmpty())))break;
    if(!opened&&time>progressDeadline)throw new SocketTimeoutException("手机未完成桌面服务协商");
    for(Pending p:pending.values())if(time-p.last>=350){if(p.attempts>=12){android.util.Log.w("TabletDesktopTransport","ack timeout channel="+(networking()?"network":"cast")+" pending="+pending.size()+" send="+sendNext+" receive="+receiveNext+" incoming="+incoming.size()+" fragmentBytes="+fragments.size()+" frameBytes="+frames.size());throw new IOException("手机未确认连接报文");}transmit(p);}
    if(opened){byte[] next;while((next=outgoing.poll())!=null)sendFrame(LyraProtocol.userPayload(auth,remoteNetId,networking()?next:LyraProtocol.proxyData(peerChannel,next)));}
    packet.setLength(data.length);
    try{active.receive(packet);}catch(SocketTimeoutException timeout){continue;}catch(SocketException stopped){if(closed)break;throw stopped;}
    input(data,packet.getLength());
   }
  } finally {close();if(auth!=null)auth.clear();else if(accountAuth!=null)accountAuth.clear();}
 }
 public synchronized void send(byte[] message) throws IOException {
  check();if(!opened||closeDeadline!=0)throw new IOException("桌面通道尚未建立");
  if(message.length>60000||outgoing.size()>=128)throw new IOException("桌面控制队列已满");outgoing.add(message.clone());
 }
 /** Atomically enqueue key edges as distinct application packets. */
 public synchronized void sendPair(byte[] down,byte[] up)throws IOException{
  check();if(!opened||closeDeadline!=0)throw new IOException("桌面通道尚未建立");
  if(down.length>60000||up.length>60000||outgoing.size()>126)throw new IOException("桌面控制队列已满");
  outgoing.add(down.clone());outgoing.add(up.clone());
 }
 /** The channel thread drains the final message and its ACKs, with a bounded deadline. */
 public synchronized void closeGracefully(byte[] finalMessage){
  if(closed||closeDeadline!=0)return;
  if(!opened){close();return;}
  try{send(finalMessage);closeDeadline=now()+1200;}catch(IOException e){close();}
 }
 private void sendFrame(byte[] payload) throws IOException {
  if(payload.length>MAX_FRAME)throw new IOException("桌面控制帧过大");
  int count=(payload.length+1099)/1100;if(pending.size()+count>WINDOW)throw new IOException("桌面控制发送窗口已满");
  for(int i=0;i<count;i++){
   int start=i*1100,len=Math.min(1100,payload.length-start);
   byte[] data=ByteBuffer.allocate(24+len).order(ByteOrder.LITTLE_ENDIAN).putInt(CONV).put((byte)81).put((byte)(count-i-1)).putShort((short)WINDOW).putInt((int)now()).putInt(sendNext).putInt(receiveNext).putInt(len).put(payload,start,len).array();
   Pending p=new Pending(data);pending.put(sendNext++,p);transmit(p);
  }
 }
 private void transmit(Pending p) throws IOException {check();ByteBuffer.wrap(p.data).order(ByteOrder.LITTLE_ENDIAN).putInt(8,(int)now()).putInt(16,receiveNext);socket.send(new DatagramPacket(p.data,p.data.length));p.last=now();p.attempts++;}
 private void input(byte[] data,int length) throws Exception {
  ByteBuffer b=ByteBuffer.wrap(data,0,length).order(ByteOrder.LITTLE_ENDIAN);
  while(b.remaining()>=24){
   int conv=b.getInt(),cmd=b.get()&255,fragment=b.get()&255;b.getShort();int ts=b.getInt(),sn=b.getInt(),una=b.getInt();long len=b.getInt()&0xffffffffL;
   if(conv!=CONV||len>b.remaining()||una<0||una>sendNext)throw new IOException("手机返回无效控制报文");
   for(Iterator<Integer> it=pending.keySet().iterator();it.hasNext();)if(it.next()<una)it.remove();
   byte[] payload=new byte[(int)len];b.get(payload);
   if(cmd==82){pending.remove(sn);continue;}if(cmd!=81)continue;
   if(sn>=receiveNext){if(sn-receiveNext>=WINDOW)throw new IOException("桌面控制接收窗口越界");if(!incoming.containsKey(sn)){byte[] part=new byte[payload.length+1];part[0]=(byte)fragment;System.arraycopy(payload,0,part,1,payload.length);incoming.put(sn,part);}}
   // ACK before running application callbacks, which may initialize a decoder.
   byte[] ack=ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putInt(CONV).put((byte)82).put((byte)0).putShort((short)WINDOW).putInt(ts).putInt(sn).putInt(receiveNext).putInt(0).array();socket.send(new DatagramPacket(ack,ack.length));
   while(incoming.containsKey(receiveNext)){
    byte[] part=incoming.remove(receiveNext++);if(fragments.size()+part.length-1>MAX_FRAME)throw new IOException("桌面控制消息超出限制");
    fragments.write(part,1,part.length-1);if(part[0]==0){byte[] complete=fragments.toByteArray();fragments.reset();consume(complete);}
   }
  }
  if(b.hasRemaining())throw new IOException("桌面控制报文被截断");
 }
 private void consume(byte[] bytes) throws Exception {
  if(frames.size()+bytes.length>MAX_FRAME*2)throw new IOException("桌面控制帧缓存超限");frames.write(bytes);byte[] data=frames.toByteArray();int at=0;
  while(data.length-at>=4){int len=((data[at+2]&255)<<8)|(data[at+3]&255);if(len<4)throw new IOException("桌面控制帧长度无效");if(data.length-at<len)break;handle(Arrays.copyOfRange(data,at,at+len));at+=len;}
  frames.reset();frames.write(data,at,data.length-at);
 }
 private void handle(byte[] frame) throws Exception {
  if(LyraProtocol.isSyncResponse(frame)&&!synced){synced=true;state("已发现手机，协商妙享桌面服务");sendFrame(accountAuth==null?LyraProtocol.logicalRequest(service,48):LyraProtocol.logicalRequest(service,16,accountAuth.accountFeature(),localNetId));return;}
  byte[] heartbeat=LyraProtocol.heartbeatResponse(frame);if(heartbeat!=null){sendFrame(heartbeat);return;}
  if(auth!=null&&auth.ready()){
   byte[] payload=LyraProtocol.receivedPayload(frame,auth);
   if(payload!=null){
    if(networking()){listener.received(payload);return;}
    if(payload.length<16||payload[0]!=16)throw new IOException("桌面通道封包无效");int type=payload[2]&255;
    if(type==6&&!opened){Map<Integer,Object> f=LyraProtocol.fields(Arrays.copyOfRange(payload,16,payload.length));if(!Long.valueOf(1).equals(f.get(1))||!Long.valueOf(0).equals(f.getOrDefault(3,0L)))throw new IOException("手机拒绝桌面代理通道");peerChannel=((Long)f.getOrDefault(2,0L)).intValue();if(peerChannel<=0)throw new IOException("桌面代理响应缺少对端编号");opened=true;state("桌面业务通道已建立，等待屏幕授权");listener.opened();}
    else if(type==1){if(!opened||payload.length<28)throw new IOException("未建立的桌面数据通道");int packetLength=((payload[22]&255)<<8)|(payload[23]&255);if(payload[20]!=(byte)0x82||packetLength!=payload.length-20||payload[24]!=0||payload[25]!=0||payload[26]!=0||payload[27]!=1)throw new IOException("暂不支持此桌面业务分片");listener.received(Arrays.copyOfRange(payload,28,payload.length));}
    else if(type==7)throw new PeerClosedException("手机已断开妙享桌面，点击手机可重新连接");return;
   }
  }
  LyraProtocol.LogicalMessage message=LyraProtocol.logicalMessage(frame,auth);if(message==null)return;
  if(message.type==5&&auth==null){
   remoteNetId=message.localNetId;state(accountAuth==null?"手机要求鉴权（级别 "+message.trustLevel+"），协商本应用连接":"正在与手机交换同账号设备证书");auth=accountAuth==null?new LyraAuth():accountAuth;sendFrame(LyraProtocol.authFrame(auth.start(),remoteNetId,localNetId));
  }else if(message.type==6&&auth!=null&&!auth.ready()&&message.authData!=null){
   auth.accept(message.authData);byte[] next=auth.nextHandshake();if(next!=null){sendFrame(LyraProtocol.authFrame(next,remoteNetId,localNetId));state("手机证书已验证，等待双方配对确认");}
   if(auth.ready()){ready=true;state(accountAuth==null?"连接密钥已协商，申请妙享桌面服务":"同账号证书握手完成，申请妙享桌面服务");sendFrame(LyraProtocol.encryptedRequest(auth,remoteNetId,identity,service,localNetId));requested=true;}
  }else if(message.type==2){
   if(!ready||!requested)throw new IOException("手机在鉴权前返回连接成功");
   Object raw=LyraProtocol.fields(message.raw).get(3);if(!(raw instanceof byte[]))throw new IOException("服务响应缺少内容");
   int code=((Long)LyraProtocol.fields((byte[])raw).getOrDefault(1,0L)).intValue();if(code!=0)throw new IOException("手机拒绝妙享桌面服务（"+code+"）");
   sendFrame(LyraProtocol.responseAck(auth,remoteNetId,localNetId));
   if(networking()){opened=true;state("设备上线通道已建立");listener.opened();}
   else{sendFrame(LyraProtocol.userPayload(auth,remoteNetId,LyraProtocol.proxyRequest(localNetId)));state("手机已接受服务，建立桌面控制通道");}
  }else if(message.type==4){throw new PeerClosedException("手机已断开妙享桌面，点击手机可重新连接");}
 }
 @Override public synchronized void close(){closed=true;opened=false;DatagramSocket active=socket;if(active!=null)active.close();outgoing.clear();}
}
