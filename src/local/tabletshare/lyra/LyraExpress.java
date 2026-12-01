package local.tabletshare.lyra;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Consumer;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import local.tabletshare.FileTransfer;

/** Express messages carried by an authenticated Continuity channel. */
final class LyraExpress implements AutoCloseable {
 private final List<Socket> sockets=new ArrayList<>();
 private volatile boolean closed;
 private final Consumer<String> log;
 private byte[] key;
 LyraExpress(Consumer<String> log){this.log=log;}
 static byte[] node(int type,int tag,byte[] body){return ByteBuffer.allocate(8+body.length).putInt(type<<16|tag).putInt(body.length).put(body).array();}
 static byte[] integer(int tag,int value){return node(3,tag,ByteBuffer.allocate(4).putInt(value).array());}
 static byte[] choice(int branch,byte[]... children){return node(0x101,65535,LyraProtocol.concat(ByteBuffer.allocate(2).putShort((short)branch).array(),node(0x100,branch,LyraProtocol.concat(children))));}
 static byte[] business(int id,byte[] data){return choice(2,integer(0,id),node(5,1,data),node(1,2,new byte[]{0}));}
 static byte[] longInteger(int tag,long value){return node(4,tag,ByteBuffer.allocate(8).putLong(value).array());}
 static byte[] string(int tag,String value){return node(5,tag,value.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 static byte[] stream(int id,FileTransfer.Source file){return choice(3,integer(0,0),integer(1,id),longInteger(2,file.size),string(3,""),string(4,file.name),string(5,Integer.toString(id)));}
 static byte[] streamlet(int id,long offset,int size){return choice(256,string(0,""),integer(1,id),longInteger(2,offset),integer(3,size));}
 static byte[] encode(byte[] key,byte[] plain) throws Exception {
  byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
  byte[] encrypted=cipher.doFinal(plain);
  return LyraProtocol.concat(iv,Arrays.copyOfRange(encrypted,encrypted.length-16,encrypted.length),Arrays.copyOf(encrypted,encrypted.length-16));
 }
 void sendFile(int id,FileTransfer.Source file,java.util.function.LongConsumer progress) throws Exception {
  Socket socket;synchronized(sockets){if(closed||sockets.isEmpty())throw new IOException("文件连接已关闭");socket=sockets.get(0);}
  OutputStream out=socket.getOutputStream();long offset=0;byte[] buffer=new byte[256*1024];
  try(InputStream input=file.openStream()){
   if(input==null)throw new IOException("无法打开文件");
   while(true){if(closed)throw new InterruptedIOException("传输已停止");int size=input.read(buffer);if(size==0)continue;if(size<0)size=0;
    if(offset+size>file.size||size==0&&offset!=file.size)throw new IOException("文件大小已改变");
    byte[] meta=streamlet(id,offset,size);
    byte[] encoded=encode(key,LyraProtocol.concat(Arrays.copyOf(buffer,size),meta,ByteBuffer.allocate(2).putShort((short)meta.length).array()));
    out.write(ByteBuffer.allocate(10).putShort((short)0).putInt(0).putInt(encoded.length).array());out.write(encoded);out.flush();
    offset+=size;progress.accept(offset);if(size==0)break;
   }
  }
  log.accept("文件正文已写入连接："+offset+" 字节，等待手机确认");
 }
 static void requireRequestId(Map<Integer,Object> body,int expected) throws IOException {if(!Long.valueOf(expected).equals(body.get(1)))throw new IOException("文件回应的请求编号不匹配");}
 static final class Frame {int branch;Map<Integer,byte[]> fields;Map<Integer,Integer> types;}
 static Frame parse(byte[] data) throws IOException {
  if(data.length<18)throw new IOException("Express 消息不完整");ByteBuffer b=ByteBuffer.wrap(data);
  if(b.getInt()!=0x0101ffff||b.getInt()!=data.length-8)throw new IOException("Express 根消息无效");
  Frame f=new Frame();f.branch=b.getShort()&65535;
  if(b.getInt()!=(0x01000000|f.branch)||b.getInt()!=b.remaining())throw new IOException("Express 消息分支无效");
  f.fields=new HashMap<>();f.types=new HashMap<>();while(b.hasRemaining()){
   if(b.remaining()<8)throw new IOException("Express 字段不完整");int header=b.getInt(),tag=header&65535,n=b.getInt();f.types.put(tag,header>>>16);
   if(n<0||n>b.remaining())throw new IOException("Express 字段长度无效");byte[] v=new byte[n];b.get(v);if(f.fields.put(tag,v)!=null)throw new IOException("Express 重复字段");
  }return f;
 }
 static int intField(Frame f,int tag) throws IOException {byte[] v=f.fields.get(tag);if(v==null||v.length!=4||!Integer.valueOf(3).equals(f.types.get(tag)))throw new IOException("Express 缺少整数参数 "+tag);return ByteBuffer.wrap(v).getInt();}
 void connect(InetAddress host,Frame handshake) throws Exception {
  int port=intField(handshake,3);byte[] count=handshake.fields.get(5);key=handshake.fields.get(4);
  if(port<1||port>65535||count==null||count.length!=1||(count[0]&255)<1||(count[0]&255)>8||key==null||key.length!=16)throw new IOException("Express 数据端口参数无效");
  for(int i=0;i<(count[0]&255);i++){
   Socket s=new Socket();synchronized(sockets){if(closed){s.close();throw new InterruptedIOException("传输已停止");}sockets.add(s);}
   s.connect(new InetSocketAddress(host,port),5000);s.setSoTimeout(15000);s.setTcpNoDelay(true);
  }
  log.accept("Express 文件层已连接："+(count[0]&255)+" 条数据连接，端口 "+port);
 }
 @Override public void close(){closed=true;synchronized(sockets){for(Socket s:sockets)try{s.close();}catch(IOException ignored){}sockets.clear();}}
}
