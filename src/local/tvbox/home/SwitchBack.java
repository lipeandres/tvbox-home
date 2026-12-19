package local.tvbox.home;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Shown as "Custom Home" in Google TV's app list: opens this launcher and makes it the default home again. */
public class SwitchBack extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        startActivity(new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if (!HomeFixer.isDefault(this)) HomeFixer.makeDefault(this, null);
        finish();
    }
}
