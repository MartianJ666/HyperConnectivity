package local.tabletshare.lyra;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Map;
import static local.tabletshare.lyra.LyraProtocol.*;

/** Authenticated continuity device/service synchronization (networking module 0). */
public final class LyraNetworking {
 private LyraNetworking(){}
 public static boolean syncAccepted(byte[] payload){
  if(payload.length<2||payload[0]!=0)return false;
  Map<Integer,Object> outer=fields(Arrays.copyOfRange(payload,1,payload.length));
  if(!Long.valueOf(2).equals(outer.get(1))||!(outer.get(6) instanceof byte[]))return false;
  Map<Integer,Object> reply=fields((byte[])outer.get(6));
  if(!Long.valueOf(0).equals(reply.getOrDefault(1,0L)))throw new IllegalArgumentException("手机拒绝设备同步");
  return reply.get(3) instanceof byte[];
 }
 public static byte[] announce(String installationId,String userId,String name,String model,LyraAccountAuth.Identity identity)throws Exception{
  MessageDigest sha=MessageDigest.getInstance("SHA-256");
  byte[] did=sha.digest(installationId.getBytes(StandardCharsets.UTF_8));
  byte[] uid=sha.digest(userId.getBytes(StandardCharsets.UTF_8));
  // These fields name the interoperable service, not the signed APK identity.
  // Status v12: desktop, connectivity, current user, WLAN transport and permission feedback.
  byte[] service=concat(text(1,"cast"),text(2,"com.xiaomi.mirror"),bytes(3,new byte[]{12,0x4c,0x40,0x10}));
  byte[] random=new byte[32];new java.security.SecureRandom().nextBytes(random);
  byte[] der=java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(new java.io.ByteArrayInputStream(identity.certificate())).getEncoded();
  byte[] feature=concat(number(1,3),bytes(4,concat(bytes(1,random),bytes(2,der),bytes(3,identity.sign(random)))));
  byte[] group=concat(number(1,1),bytes(3,feature));
  byte[] dev=concat(text(1,name),number(2,2),text(3,hex(did)),text(4,hex(uid)),number(8,1),
   number(10,1),bytes(14,service),bytes(15,group),number(16,1),text(23,hex(Arrays.copyOf(did,4))),text(24,model));
  Arrays.fill(uid,(byte)0);
  return concat(new byte[]{0},number(1,1),number(3,1),bytes(5,concat(number(1,1),bytes(2,dev))));
 }
 private static String hex(byte[] data){StringBuilder s=new StringBuilder();for(byte b:data)s.append(String.format(java.util.Locale.ROOT,"%02X",b&255));return s.toString();}
 /** Structural diagnostics only: never return device, account, or group contents. */
 public static String describe(byte[] payload){
  if(payload.length<2)return "empty";
  Map<Integer,Object> f=fields(Arrays.copyOfRange(payload,1,payload.length));
  StringBuilder s=new StringBuilder("module=").append(payload[0]&255);
  for(Map.Entry<Integer,Object> e:f.entrySet())s.append(" f").append(e.getKey()).append('=').append(e.getValue() instanceof byte[]?"bytes["+((byte[])e.getValue()).length+"]":e.getValue());
  if(f.get(6) instanceof byte[]){for(Map.Entry<Integer,Object> e:fields((byte[])f.get(6)).entrySet())s.append(" r").append(e.getKey()).append('=').append(e.getValue() instanceof byte[]?"bytes["+((byte[])e.getValue()).length+"]":e.getValue());}
  if(f.get(6) instanceof byte[]){Object d=fields((byte[])f.get(6)).get(3);if(d instanceof byte[]){Map<Integer,Object> df=fields((byte[])d);for(int tag:new int[]{2,3,4,10,15,23}){Object v=df.get(tag);s.append(" d").append(tag).append('=').append(v instanceof byte[]?"bytes["+((byte[])v).length+"]":v);if(tag==15&&v instanceof byte[])for(Map.Entry<Integer,Object> e:fields((byte[])v).entrySet())s.append(" g").append(e.getKey()).append('=').append(e.getValue() instanceof byte[]?"bytes["+((byte[])e.getValue()).length+"]":e.getValue());}}}
  return s.toString();
 }
}
