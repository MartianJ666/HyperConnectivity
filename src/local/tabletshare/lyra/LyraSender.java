package local.tabletshare.lyra;
import local.tabletshare.FileTransfer;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

/** Experimental LAN sender. Success is never reported before a file task completes. */
public final class LyraSender implements AutoCloseable {
 private static final int CONV=0x12345678;
 private volatile boolean closed;private volatile DatagramSocket socket;
 private final Consumer<String> status;private final File directory;private final byte[] channelUserInfo;
 private int sendNext,receiveNext;private boolean synced,authWait;
 private LyraAuth auth;private int remoteNetId;
 private volatile LyraExpress express;private volatile Exception dataError;private Thread dataThread;
 private final java.util.concurrent.ConcurrentLinkedQueue<byte[]> outgoing=new java.util.concurrent.ConcurrentLinkedQueue<>();
 private InetAddress peerAddress;private byte[] fileInvitation;
 private int peerChannel;
 private List<FileTransfer.Source> sourceFiles;private int fileIndex,businessSequence=1;private String taskId;
 private boolean invitationAccepted,streamStarted,completionRequested,completed;private volatile long fileBytesSent;
 private volatile long totalBytes,lastProgressAt;private volatile FileTransfer.Progress progress=(n,total)->{};
 public void progress(FileTransfer.Progress listener){progress=listener==null?(n,total)->{}:listener;}
 private String phase="连接设备";
 private final TreeMap<Integer,byte[]> incoming=new TreeMap<>();
 private final LinkedHashMap<Integer,Pending> pending=new LinkedHashMap<>();
 private final ByteArrayOutputStream fragments=new ByteArrayOutputStream(),frames=new ByteArrayOutputStream();
 private PrintWriter trace;
 private static final class Pending {byte[] data;long last;int attempts;Pending(byte[] data){this.data=data;}}
 public LyraSender(android.content.Context context,File directory,Consumer<String> status){
  this.directory=directory;this.status=status;
  try{android.content.pm.PackageInfo info=context.getPackageManager().getPackageInfo(context.getPackageName(),android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
   byte[] digest=MessageDigest.getInstance("SHA-256").digest(info.signingInfo.getApkContentsSigners()[0].toByteArray());
   StringBuilder value=new StringBuilder();for(byte b:digest){if(value.length()>0)value.append(':');value.append(String.format(Locale.ROOT,"%02X",b&255));}
   channelUserInfo=LyraProtocol.channelUserInfo(context.getPackageName(),value.toString());
  }catch(Exception e){throw new IllegalStateException("无法读取本应用签名",e);}
 }
 private static long now(){return System.nanoTime()/1_000_000L;}
 private void check() throws IOException {if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("已停止局域网发送");}
 private synchronized void note(String text){if(trace!=null){trace.println(System.currentTimeMillis()+" "+text);trace.flush();}status.accept("局域网："+text);}
 public void send(LanDiscovery.Target target,List<FileTransfer.Source> sources) throws Exception {
  if(sources.isEmpty()||sources.size()>256)throw new IOException("请选择 1 至 256 个文件");
  if(!directory.exists()&&!directory.mkdirs())throw new IOException("无法创建发送日志目录");
  String task=Long.toString(System.currentTimeMillis());
  JSONObject result=new JSONObject().put("targetId",target.id).put("host",target.address.getHostAddress()).put("port",target.port).put("fileBytesSent",0).put("success",false);
  JSONArray fileInfo=new JSONArray();result.put("files",fileInfo);
  try(PrintWriter output=new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(directory,task+".log")),"UTF-8"))){
   trace=output;
   try {
    long total=0;byte[] buffer=new byte[65536];
    for(FileTransfer.Source source:sources){
     check();if(source.size<0)throw new IOException("无法取得文件大小："+source.name);
     total=Math.addExact(total,source.size);if(total>16L*1024*1024*1024)throw new IOException("文件总量超过 16 GB");
     note("正在核对待发送文件："+source.name+"，"+source.size+" 字节");
     MessageDigest digest=MessageDigest.getInstance("SHA-256");long count=0;
     try(InputStream in=source.openStream()){if(in==null)throw new IOException("无法打开文件");int n;while((n=in.read(buffer))!=-1){check();count+=n;if(count>source.size)throw new IOException("文件大小已改变");digest.update(buffer,0,n);}}
     if(count!=source.size)throw new IOException("文件大小已改变："+source.name);
     fileInfo.put(new JSONObject().put("name",source.name).put("mime",source.mimeType).put("size",count).put("sha256",hex(digest.digest())));
    }
    totalBytes=total;note("待发送 "+sources.size()+" 个文件，共 "+total+" 字节；正在连接 "+target.name);
    peerAddress=target.address;
    sourceFiles=new ArrayList<>(sources);taskId=task;
    ByteArrayOutputStream infos=new ByteArrayOutputStream();
    for(int i=0;i<sources.size();i++){
     FileTransfer.Source source=sources.get(i);
     byte[] info=LyraProtocol.concat(LyraProtocol.text(1,source.name),LyraProtocol.number(2,source.size),LyraProtocol.text(3,Integer.toString(i+1)),LyraProtocol.text(5,source.mimeType));
     infos.write(LyraProtocol.bytes(5,info));
    }
    byte[] request=LyraProtocol.concat(LyraProtocol.number(1,1),LyraProtocol.text(2,"互联服务"),LyraProtocol.text(3,task),infos.toByteArray(),LyraProtocol.text(7,"android.intent.action.SEND"),LyraProtocol.text(10,"com.quastars.xmconnect"));
    fileInvitation=LyraProtocol.concat(LyraProtocol.number(1,1),LyraProtocol.bytes(2,request));
    DatagramSocket active=new DatagramSocket();socket=active;check();active.connect(target.address,target.port);active.setSoTimeout(80);
    result.put("localPort",active.getLocalPort());note("建立 Lyra 连接，端口 "+target.port+"，本地端口 "+active.getLocalPort());
    sendFrame(LyraProtocol.request());long deadline=now()+90000,lastBytes=0;int lastFile=0;
    while(now()<deadline){
     check();if(dataError!=null)throw dataError;long time=now();
     if(fileBytesSent!=lastBytes||fileIndex!=lastFile){lastBytes=fileBytesSent;lastFile=fileIndex;deadline=time+90000;}
     byte[] next;while((next=outgoing.poll())!=null)sendFrame(LyraProtocol.userPayload(auth,remoteNetId,LyraProtocol.proxyData(peerChannel,next)));
     for(Map.Entry<Integer,Pending> entry:pending.entrySet()){
      Pending packet=entry.getValue();if(time-packet.last>=350){if(packet.attempts>=12)throw new IOException("连接报文未获确认，文件尚未发送");transmit(packet);}
     }
     byte[] bytes=new byte[65507];DatagramPacket packet=new DatagramPacket(bytes,bytes.length);
     try{active.receive(packet);}catch(SocketTimeoutException e){continue;}
     output.println(System.currentTimeMillis()+" RX "+hex(Arrays.copyOf(bytes,packet.getLength())));output.flush();
     input(bytes,packet.getLength());
     if(completed){result.put("success",true);note("手机已确认全部文件接收完成，共 "+fileBytesSent+" 字节");return;}
    }
    throw new IOException("等待超时："+phase+"；已发送正文 "+fileBytesSent+" 字节，尚未收到完整接收确认");
   }catch(Exception e){result.put("error",e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());result.put("physicalSynced",synced).put("authWait",authWait);throw e;}
   finally{result.put("fileBytesSent",fileBytesSent).put("phase",phase);close();try(Writer writer=new OutputStreamWriter(new FileOutputStream(new File(directory,task+".json")),"UTF-8")){writer.write(result.toString(2));}}
  }finally{trace=null;}
 }
 private static String hex(byte[] bytes){StringBuilder out=new StringBuilder(bytes.length*2);for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
 private void sendFrame(byte[] payload) throws IOException {
  if(payload.length>1200)throw new IOException("当前局域网版本不支持此控制报文大小");
  byte[] bytes=ByteBuffer.allocate(24+payload.length).order(ByteOrder.LITTLE_ENDIAN).putInt(CONV).put((byte)81).put((byte)0).putShort((short)128).putInt((int)now()).putInt(sendNext).putInt(receiveNext).putInt(payload.length).put(payload).array();
  Pending packet=new Pending(bytes);pending.put(sendNext++,packet);transmit(packet);
 }
 private void transmit(Pending packet) throws IOException {check();ByteBuffer.wrap(packet.data).order(ByteOrder.LITTLE_ENDIAN).putInt(8,(int)now()).putInt(16,receiveNext);socket.send(new DatagramPacket(packet.data,packet.data.length));packet.last=now();packet.attempts++;if(trace!=null){trace.println(System.currentTimeMillis()+" TX "+hex(packet.data));trace.flush();}}
 private void input(byte[] bytes,int length) throws IOException {
  ByteBuffer b=ByteBuffer.wrap(bytes,0,length).order(ByteOrder.LITTLE_ENDIAN);
  while(b.remaining()>=24){
   int conv=b.getInt(),cmd=b.get()&255,fragment=b.get()&255;b.getShort();int timestamp=b.getInt(),sequence=b.getInt(),una=b.getInt();long len=b.getInt()&0xffffffffL;
   if(conv!=CONV||len>b.remaining())throw new IOException("无效 KCP 报文长度或会话号");
   for(Iterator<Integer> it=pending.keySet().iterator();it.hasNext();)if(it.next()<una)it.remove();
   byte[] data=new byte[(int)len];b.get(data);
   if(cmd==82){pending.remove(sequence);continue;}
   if(cmd!=81)continue;
   if(sequence>=receiveNext){if(sequence-receiveNext>128)throw new IOException("接收窗口越界");if(!incoming.containsKey(sequence)){
    byte[] stored=new byte[data.length+1];stored[0]=(byte)fragment;System.arraycopy(data,0,stored,1,data.length);incoming.put(sequence,stored);
   }}
   while(incoming.containsKey(receiveNext)){
    byte[] dataPart=incoming.remove(receiveNext++);if(fragments.size()+dataPart.length-1>65536)throw new IOException("控制消息超出限制");fragments.write(dataPart,1,dataPart.length-1);
    if(dataPart[0]==0){byte[] complete=fragments.toByteArray();fragments.reset();consumeFrames(complete);}
   }
   byte[] ack=ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putInt(CONV).put((byte)82).put((byte)0).putShort((short)128).putInt(timestamp).putInt(sequence).putInt(receiveNext).putInt(0).array();
   check();socket.send(new DatagramPacket(ack,ack.length));
  }
  if(b.hasRemaining())throw new IOException("截断的 KCP 控制包");
 }
 private void consumeFrames(byte[] bytes) throws IOException {
  if(frames.size()+bytes.length>65536)throw new IOException("控制帧缓存超出限制");frames.write(bytes,0,bytes.length);byte[] all=frames.toByteArray();int at=0;
  while(all.length-at>=4){int size=((all[at+2]&255)<<8)|(all[at+3]&255);if(size<4||size>8192)throw new IOException("无效 Lyra 控制帧大小");if(size>all.length-at)break;handle(Arrays.copyOfRange(all,at,at+size));at+=size;}
  frames.reset();frames.write(all,at,all.length-at);
 }
 private void handle(byte[] frame) throws IOException {
  try{byte[] payload=LyraProtocol.receivedPayload(frame,auth);if(payload!=null){
   note("收到业务通道数据：类型 "+(payload.length>2?(payload[2]&255):-1)+"，"+payload.length+" 字节");
   if(payload.length>=16&&payload[2]==6&&peerChannel==0){
    Map<Integer,Object> info=LyraProtocol.fields(Arrays.copyOfRange(payload,16,payload.length));
    int error=((Long)info.getOrDefault(3,0L)).intValue();peerChannel=((Long)info.getOrDefault(2,0L)).intValue();
    if(error!=0||peerChannel<1)throw new IOException("手机数据通道创建失败："+error);
    note("数据通道已建立，等待 Express 文件层握手");
   }
   if(payload.length>=28&&payload[2]==1){
    ByteBuffer rtm=ByteBuffer.wrap(payload,20,payload.length-20);
    if((rtm.get()&255)!=0x82)throw new IOException("文件控制报文标识无效");rtm.get();
    if((rtm.getShort()&65535)!=payload.length-20||rtm.getShort()!=0||rtm.getShort()!=1)throw new IOException("暂不支持此文件控制报文分片");
    LyraExpress.Frame event=LyraExpress.parse(Arrays.copyOfRange(payload,28,payload.length));
    if(event.branch==1&&dataThread==null){
     express=new LyraExpress(this::note);
     dataThread=new Thread(()->{try{express.connect(peerAddress,event);outgoing.add(LyraExpress.business(1,fileInvitation));note("正在发送文件邀请，等待手机确认");}catch(Exception e){if(!closed){dataError=e;note("文件数据通道："+e.toString());}}},"Lyra-Express");dataThread.start();
    }else if(event.branch==2){byte[] message=event.fields.get(1);if(message!=null)handleBusiness(message);}
    else if(event.branch==4){
     int id=LyraExpress.intField(event,1),code=LyraExpress.intField(event,2);
     if(!invitationAccepted||id!=fileIndex+1||streamStarted)throw new IOException("文件开始回应与当前任务不匹配");
     if(code!=1&&code!=2)throw new IOException("手机不支持的文件接收模式："+code);
     streamStarted=true;phase="发送文件正文";FileTransfer.Source source=sourceFiles.get(fileIndex);long before=fileBytesSent;
     new Thread(()->{try{express.sendFile(id,source,n->{fileBytesSent=before+n;long time=now();if(time-lastProgressAt>=250||fileBytesSent==totalBytes){lastProgressAt=time;try{progress.onProgress(fileBytesSent,totalBytes);}catch(RuntimeException ignored){}}});}catch(Exception e){if(!closed)dataError=e;}},"Lyra-File").start();
    }else if(event.branch==5){
     int id=LyraExpress.intField(event,1),code=LyraExpress.intField(event,2);
     if(!streamStarted||id!=fileIndex+1)throw new IOException("文件完成回应与当前任务不匹配");
     if(code!=1)throw new IOException("手机接收文件流失败："+code);
     note("手机已确认文件流："+sourceFiles.get(fileIndex).name);fileIndex++;streamStarted=false;requestNextFile();
    }
   }
   return;
  }}catch(java.security.GeneralSecurityException e){throw new IOException("业务通道数据解密失败",e);}
  if(LyraProtocol.isSyncResponse(frame)&&!synced){synced=true;note("手机已完成设备信息同步，正在协商文件服务");sendFrame(LyraProtocol.logicalRequest());return;}
  byte[] heartbeat=LyraProtocol.heartbeatResponse(frame);if(heartbeat!=null){sendFrame(heartbeat);return;}
  LyraProtocol.LogicalMessage message;try{message=LyraProtocol.logicalMessage(frame,auth);}catch(java.security.GeneralSecurityException e){throw new IOException("鉴权响应解密失败",e);}if(message==null)return;
  if(message.type==5){authWait=true;remoteNetId=message.localNetId;note("收到文件服务协商，正在发起正常 ECDH 鉴权");if(auth==null){auth=new LyraAuth();try{sendFrame(LyraProtocol.authFrame(auth.start(),remoteNetId));}catch(java.security.GeneralSecurityException e){throw new IOException("无法初始化鉴权密钥",e);}}}
  else if(message.type==6){note("收到原厂鉴权响应："+(message.authData==null?"无数据":auth.describe(message.authData)));if(auth!=null&&!auth.ready()&&message.authData!=null){try{auth.accept(message.authData);authWait=false;note("已完成 ECDH 密钥协商，正在发送加密文件服务请求");sendFrame(LyraProtocol.encryptedRequest(auth,remoteNetId,channelUserInfo));}catch(java.security.GeneralSecurityException e){throw new IOException("鉴权密钥协商失败："+e.getMessage(),e);}}}
  else if(message.type==2){
   note("收到文件服务连接响应："+hex(message.raw));
   Map<Integer,Object> response=LyraProtocol.fields((byte[])LyraProtocol.fields(message.raw).get(3));
   int code=((Long)response.getOrDefault(1,0L)).intValue();if(code!=0)throw new IOException("手机拒绝文件服务连接（"+code+"）");
   try{sendFrame(LyraProtocol.responseAck(auth,remoteNetId));note("手机已接受文件服务，正在建立数据通道");sendFrame(LyraProtocol.userPayload(auth,remoteNetId,LyraProtocol.proxyRequest()));}catch(java.security.GeneralSecurityException e){throw new IOException("连接确认加密失败",e);}
  }
  else if(message.type==4)throw new IOException("手机关闭文件服务连接（"+message.code+"）；阶段："+phase+"，已发送正文 "+fileBytesSent+" 字节");
 }
 private void handleBusiness(byte[] message) throws IOException {
  note("收到文件业务回应："+hex(message));Map<Integer,Object> envelope=LyraProtocol.fields(message);
  int tag=((Long)envelope.getOrDefault(1,0L)).intValue();Object raw=envelope.get(2);
  if(!(raw instanceof byte[]))throw new IOException("文件业务回应缺少内容");Map<Integer,Object> body=LyraProtocol.fields((byte[])raw);
  if(tag==2&&!invitationAccepted){
   LyraExpress.requireRequestId(body,1);
   int reason=((Long)body.getOrDefault(3,0L)).intValue();if(reason!=0)throw new IOException("手机拒绝接收："+reason);
   invitationAccepted=true;note("手机已同意接收文件");requestNextFile();
  }else if(tag==8&&completionRequested){LyraExpress.requireRequestId(body,2);completed=true;phase="手机确认接收完成";}
  else if(tag==3||tag==5)throw new IOException("手机取消或报告传输错误："+hex(message));
 }
 private void requestNextFile(){
  if(fileIndex<sourceFiles.size()){phase="等待文件流开始确认";outgoing.add(LyraExpress.stream(fileIndex+1,sourceFiles.get(fileIndex)));}
  else{completionRequested=true;phase="等待任务完成确认";byte[] body=LyraProtocol.concat(LyraProtocol.number(1,2),LyraProtocol.text(2,taskId));outgoing.add(LyraExpress.business(++businessSequence,LyraProtocol.concat(LyraProtocol.number(1,7),LyraProtocol.bytes(2,body))));}
 }
 @Override public void close(){closed=true;DatagramSocket active=socket;if(active!=null)active.close();LyraExpress data=express;if(data!=null)data.close();}
}
