package org.example.observerfixture;
import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
public final class MainActivity extends Activity {
    private Button button(LinearLayout root, int id, String label, boolean enabled) {
        Button b = new Button(this);
        b.setId(id); b.setText(label); b.setAllCaps(false); b.setEnabled(enabled);
        root.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setId(R.id.root); root.setOrientation(LinearLayout.VERTICAL);
        int p = (int)(16 * getResources().getDisplayMetrics().density);
        root.setPadding(p,p,p,p);
        Button normal = button(root,R.id.normal,"Probe",true);
        button(root,R.id.disabled,"Disabled",false);
        button(root,R.id.duplicate_a,"Duplicate",true);
        button(root,R.id.duplicate_b,"Duplicate",true);
        Button hidden = button(root,R.id.hidden,"Hidden initially",true);
        hidden.setVisibility(View.GONE);
        normal.setOnClickListener(v -> {normal.setText("Changed"); hidden.setVisibility(View.VISIBLE);});
        setContentView(root);
    }
}
