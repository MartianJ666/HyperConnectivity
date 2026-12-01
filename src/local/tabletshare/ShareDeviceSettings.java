package local.tabletshare;
import android.content.Context;
public final class ShareDeviceSettings {
 private ShareDeviceSettings(){}
 public static ShareDeviceProfile load(Context context){android.content.SharedPreferences prefs=context.getSharedPreferences("share_device_profile",0);try{return new ShareDeviceProfile(prefs.getString("name","Xiaomi Pad 7 Pro"),prefs.getInt("preset",0));}catch(IllegalArgumentException e){return new ShareDeviceProfile("Xiaomi Pad 7 Pro",0);}}
 public static void save(Context context,ShareDeviceProfile profile){context.getSharedPreferences("share_device_profile",0).edit().putString("name",profile.name).putInt("preset",profile.preset).apply();}
}
