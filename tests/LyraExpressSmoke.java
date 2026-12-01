package local.tabletshare.lyra;

import local.tabletshare.FileTransfer;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** Captured control fixtures plus an independent TCP receiver for file framing. */
public final class LyraExpressSmoke {
 static void require(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}
 static byte[] unhex(String value){byte[] b=new byte[value.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);return b;}
 interface Checked {void run() throws Exception;}
 static void rejected(Checked task) throws Exception {try{task.run();throw new AssertionError("Malformed input accepted");}catch(IOException expected){}}
 public static void main(String[] args) throws Exception {
  byte[] captured=unhex("0101ffff0000002e00040100000400000024000300000000000400000000000300010000000400000001000300020000000400000002");
  LyraExpress.Frame begin=LyraExpress.parse(captured);
  require(begin.branch==4&&LyraExpress.intField(begin,1)==1&&LyraExpress.intField(begin,2)==2,"Original file-mode fixture");
  rejected(()->LyraExpress.parse(Arrays.copyOf(captured,captured.length-1)));
  byte[] invalid=captured.clone();invalid[25]=127;rejected(()->LyraExpress.parse(invalid));
  rejected(()->LyraExpress.parse(LyraExpress.choice(2,LyraExpress.integer(1,1),LyraExpress.integer(1,2))));
  rejected(()->LyraExpress.intField(LyraExpress.parse(LyraExpress.choice(2,LyraExpress.node(5,1,new byte[4]))),1));
  LyraExpress.requireRequestId(LyraProtocol.fields(unhex("0802")),2);
  rejected(()->LyraExpress.requireRequestId(LyraProtocol.fields(unhex("0801")),2));
  System.out.println("PASS: captured receive mode, malformed TLV, field types, request correlation");
  byte[] key=new byte[16],file=new byte[700013];new Random(72).nextBytes(file);
  ExecutorService pool=Executors.newSingleThreadExecutor();
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());LyraExpress sender=new LyraExpress(s->{})){
   Future<Void> receiver=pool.submit(()->{
    try(Socket peer=server.accept()){
     peer.setSoTimeout(5000);DataInputStream in=new DataInputStream(peer.getInputStream());
     for(int id=1;id<=2;id++){
      ByteArrayOutputStream received=new ByteArrayOutputStream();int chunks=0;
      while(true){
       require(in.readUnsignedShort()==0&&in.readInt()==0,"TCP header");int length=in.readInt();require(length>=28&&length<300000,"Encoded length");
       byte[] frame=new byte[length];in.readFully(frame);
       Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Arrays.copyOf(frame,12)));
       byte[] body=new byte[length-12];System.arraycopy(frame,28,body,0,length-28);System.arraycopy(frame,12,body,length-28,16);
       byte[] plain=cipher.doFinal(body);int metaSize=ByteBuffer.wrap(plain,plain.length-2,2).getShort()&65535;
       require(metaSize==66,"Native streamlet metadata length");int dataSize=plain.length-2-metaSize;ByteBuffer meta=ByteBuffer.wrap(plain,dataSize,metaSize);
       require(meta.getInt()==0x0101ffff&&meta.getInt()==58&&meta.getShort()==256,"Streamlet root");
       require(meta.getInt()==0x01000100&&meta.getInt()==48,"Streamlet group");
       require(meta.getInt()==0x00050000&&meta.getInt()==0,"External payload marker");
       require(meta.getInt()==0x00030001&&meta.getInt()==4&&meta.getInt()==id,"Stream id");
       require(meta.getInt()==0x00040002&&meta.getInt()==8&&meta.getLong()==received.size(),"File offset");
       require(meta.getInt()==0x00030003&&meta.getInt()==4&&meta.getInt()==dataSize,"Chunk size");
       if(dataSize==0)break;chunks++;received.write(plain,0,dataSize);
      }
      require(Arrays.equals(received.toByteArray(),id==1?file:new byte[0]),"Received file contents");
      require(id!=1||chunks>=3,"Multiple chunks exercised");
     }
    }return null;
   });
   LyraExpress.Frame handshake=LyraExpress.parse(LyraExpress.choice(1,LyraExpress.integer(3,server.getLocalPort()),LyraExpress.node(5,4,key),LyraExpress.node(1,5,new byte[]{1})));
   sender.connect(InetAddress.getLoopbackAddress(),handshake);
   sender.sendFile(1,new FileTransfer.Source("sample.bin",null,file.length,()->new ByteArrayInputStream(file)),n->{});
   sender.sendFile(2,new FileTransfer.Source("empty.bin",null,0,()->new ByteArrayInputStream(new byte[0])),n->{});
   receiver.get(10,TimeUnit.SECONDS);
   rejected(()->sender.sendFile(3,new FileTransfer.Source("changed.bin",null,1,()->new ByteArrayInputStream(new byte[2])),n->{}));
   sender.close();rejected(()->sender.sendFile(4,new FileTransfer.Source("closed.bin",null,0,()->new ByteArrayInputStream(new byte[0])),n->{}));
   System.out.println("PASS: native TCP framing, AES-GCM tag order, multi-chunk contents, empty EOF, changed source, closed connection");
  }finally{pool.shutdownNow();}
 }
}
