package local.tvbox.home;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Shown as "Custom Home" in Google TV's app list: opens this launcher on demand (Google TV stays the default home). */
public class SwitchBack extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Toast.makeText(this, "Custom Home. To make it the default again, run tvbox-home-switch custom on the Mac.",
            Toast.LENGTH_LONG).show();
        startActivity(new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
}
