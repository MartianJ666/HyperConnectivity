package local.tabletshare.lyra;
import java.util.*;
import static local.tabletshare.lyra.LyraProtocol.*;
public final class DesktopFeaturesSmoke {
 public static void main(String[] args)throws Exception{
  byte[] key={4,14,0,0,0,8,1,16,7,26,6,8,4,16,0,24,1,40,1};
  if(!Arrays.equals(key,LyraDesktopProtocol.keyboard(1,7,4,0,true)))throw new AssertionError("App screen BACK down wire");
  byte[] allApps={19,5,0,0,0,8,1,18,1,42};
  if(!Arrays.equals(allApps,LyraDesktopProtocol.searchApps(1,"*")))throw new AssertionError("Original wildcard catalog request");
  byte[] window=LyraDesktopProtocol.appWindow("com.android.settings",19);Map<Integer,Object> config=fields(Arrays.copyOfRange(window,5,window.length));
  if(window[0]!=62||!Long.valueOf(1).equals(config.get(1))||!Long.valueOf(19).equals(config.get(9))||config.containsKey(5)||config.containsKey(6)||config.containsKey(7)||config.containsKey(11)||!"com.android.settings".equals(DesktopApps.string(config,4)))throw new AssertionError("Mac parallel screen allocation request");
  byte[] rows=concat(number(1,9),bytes(2,concat(text(1,"com.android.settings"),text(2,"设置"))),bytes(2,concat(text(1,"com.android.calculator2"),text(2,"计算器"))),bytes(2,concat(text(1,"com.android.settings"),text(2,"duplicate"))));
  List<DesktopApps.App> apps=DesktopApps.searchResult(rows);if(apps.size()!=2||!apps.get(1).name.equals("计算器"))throw new AssertionError("repeated apps/dedup");
  if(DesktopApps.validId("intent://bad")||DesktopApps.validId("../../tmp")||DesktopApps.validId(""))throw new AssertionError("untrusted app id");
  for(byte[] bad:new byte[][]{{18,100,1},{18,-1,-1,-1,-1,-1,-1,-1,-1,-1,2},{0},{15}})try{DesktopApps.searchResult(bad);throw new AssertionError("malformed accepted");}catch(IllegalArgumentException expected){}
  try{DesktopApps.repeated(concat(bytes(2,new byte[0]),bytes(2,new byte[0])),2,1);throw new AssertionError("row bound");}catch(IllegalArgumentException expected){}
  System.out.println("PASS navigation key wire, independent app request, repeated metadata, malformed data and app ID bounds");
 }
}
