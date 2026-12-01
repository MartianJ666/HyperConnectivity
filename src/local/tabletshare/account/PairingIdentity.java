package local.tabletshare.account;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import org.json.JSONObject;
import local.tabletshare.lyra.LyraAccountAuth;

/** A validated account certificate and a non-exportable Keystore signing handle. */
public final class PairingIdentity implements LyraAccountAuth.Identity {
 public final String installationId,discoveryId;
 private final String userId,expectedPeer;
 private final X509Certificate issuer;
 private final byte[] leafPem;
 private final PrivateKey key;
 public PairingIdentity(Context context,MiCredential credential,String expectedPeer)throws Exception{
  if(!DeviceCertificates.hasValidCertificate(context,credential))throw new GeneralSecurityException("本平板设备证书不可用，请先申请设备证书");
  userId=credential.userId;this.expectedPeer=Objects.requireNonNull(expectedPeer);
  installationId=context.getSharedPreferences("mirror_device",0).getString("id","");
  discoveryId=DeviceCsr.discoveryDeviceId(installationId);
  byte[] saved=new AtomicFile(new File(context.getNoBackupFilesDir(),"lyra-certificates.json")).readFully();
  try{JSONObject value=new JSONObject(new String(saved,StandardCharsets.UTF_8));issuer=parse(value.getString("parent").getBytes(StandardCharsets.UTF_8));leafPem=value.getString("leaf").getBytes(StandardCharsets.UTF_8);}finally{Arrays.fill(saved,(byte)0);}
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);key=(PrivateKey)store.getKey("tabletshare.lyra."+userId,null);
  if(key==null)throw new GeneralSecurityException("本平板配对密钥不存在");
 }
 private static X509Certificate parse(byte[] bytes)throws CertificateException{return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(bytes));}
 @Override public byte[] certificate(){return leafPem.clone();}
 @Override public byte[] accountFeature()throws GeneralSecurityException{return local.tabletshare.lyra.LyraProtocol.accountFeature(userId);}
 @Override public byte[] sign(byte[] challenge)throws GeneralSecurityException{
  Signature sign=Signature.getInstance("SHA256withECDSA");sign.initSign(key);sign.update(challenge);return sign.sign();
 }
 @Override public PublicKey verifyPeer(byte[] encoded)throws GeneralSecurityException{
  X509Certificate peer=parse(encoded);issuer.checkValidity();peer.checkValidity();peer.verify(issuer.getPublicKey());
  String subject=peer.getSubjectX500Principal().getName();
  String[] parts=subject.split("\\.",-1);
  if(parts.length!=4||!parts[0].equals("CN=lyra")||!parts[3].equals("1"))throw new GeneralSecurityException("对端设备证书不是小米手机身份");
  if(!subject.equals("CN="+DeviceCsr.commonName(userId,parts[2],1)))throw new GeneralSecurityException("手机与平板的小米账号不一致");
  byte[] did;
  try{did=Base64.getUrlDecoder().decode(parts[2]);}catch(IllegalArgumentException e){throw new GeneralSecurityException("手机证书设备标识无效");}
  if(did.length!=32)throw new GeneralSecurityException("手机证书设备哈希长度无效");
  StringBuilder shortId=new StringBuilder();for(int i=0;i<4;i++)shortId.append(String.format(Locale.ROOT,"%02X",did[i]&255));
  if(!shortId.toString().equalsIgnoreCase(expectedPeer))throw new GeneralSecurityException("手机证书与所选设备标识不一致");
  return peer.getPublicKey();
 }
}
