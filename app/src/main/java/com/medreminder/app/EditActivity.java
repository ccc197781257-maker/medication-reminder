package com.medreminder.app;

import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/** 添加 / 编辑用药 */
public class EditActivity extends AppCompatActivity {

    private EditText nameInput;
    private EditText dosageInput;
    private TimePicker timePicker;
    private RadioGroup repeatGroup;
    private LinearLayout weekdayContainer;
    private TextView titleView;
    private View topBar;

    private MedStore store;
    private long editingId = -1;
    private final CheckBox[] dayChecks = new CheckBox[7];
    private int selectedShape = 0;   // 图标形状 0药片 1胶囊
    private android.widget.RadioGroup shapeGroup;
    private android.widget.ImageView iconPreview;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        // 状态栏染成顶栏同款蓝色，视觉上连成一体
        getWindow().setStatusBarColor(0xFF1677FF);
        // 蓝底上用白色图标
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(false);

        setContentView(R.layout.activity_edit);

        store = new MedStore(this);

        nameInput = findViewById(R.id.input_name);
        dosageInput = findViewById(R.id.input_dosage);
        timePicker = findViewById(R.id.time_picker);
        timePicker.setIs24HourView(true);
        repeatGroup = findViewById(R.id.repeat_group);
        weekdayContainer = findViewById(R.id.weekday_container);
        titleView = findViewById(R.id.edit_title);
        topBar = findViewById(R.id.top_bar);

        dayChecks[0] = findViewById(R.id.day_sun);
        dayChecks[1] = findViewById(R.id.day_mon);
        dayChecks[2] = findViewById(R.id.day_tue);
        dayChecks[3] = findViewById(R.id.day_wed);
        dayChecks[4] = findViewById(R.id.day_thu);
        dayChecks[5] = findViewById(R.id.day_fri);
        dayChecks[6] = findViewById(R.id.day_sat);

        // 顶部栏让开状态栏：加高顶栏而不是挤占内容区
        float den = getResources().getDisplayMetrics().density;
        ViewCompat.setOnApplyWindowInsetsListener(topBar, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), bars.top, v.getPaddingRight(), v.getPaddingBottom());
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.height = (int) (56 * den) + bars.top;
            v.setLayoutParams(lp);
            return insets;
        });

        repeatGroup.setOnCheckedChangeListener((group, checkedId) -> {
            boolean daily = checkedId == R.id.repeat_daily;
            weekdayContainer.setVisibility(daily ? View.GONE : View.VISIBLE);
        });

        repeatGroup.check(R.id.repeat_daily);
        weekdayContainer.setVisibility(View.GONE);

        setupIconPicker();

        long medId = getIntent().getLongExtra("med_id", -1);
        if (medId >= 0) {
            editingId = medId;
            titleView.setText(R.string.edit_med);
            loadForEdit(medId);
        } else {
            titleView.setText(R.string.add_med);
        }

        findViewById(R.id.btn_save).setOnClickListener(v -> save());
        findViewById(R.id.btn_delete).setOnClickListener(v -> delete());
        findViewById(R.id.btn_cancel).setOnClickListener(v -> finish());
    }

    /** 颜色索引 → 圆点颜色（选中标记用） */
    /** 构建图标选择区：形状单选（药片/胶囊）+ 实时预览。颜色已统一为黑白。 */
    private void setupIconPicker() {
        shapeGroup = findViewById(R.id.shape_group);
        iconPreview = findViewById(R.id.icon_preview);

        shapeGroup.setOnCheckedChangeListener((g, checkedId) -> {
            selectedShape = checkedId == R.id.shape_capsule ? 1 : 0;
            updateIconPreview();
        });
        shapeGroup.check(R.id.shape_tablet);
        updateIconPreview();
    }

    private void updateIconPreview() {
        if (iconPreview == null) return;
        iconPreview.setImageResource(selectedShape == 1 ? R.drawable.cap_med : R.drawable.tab_med);
    }

    private void loadForEdit(long id) {
        for (Medication m : store.loadAll()) {
            if (m.id == id) {
                nameInput.setText(m.name);
                dosageInput.setText(m.dosage);
                timePicker.setHour(m.hour);
                timePicker.setMinute(m.minute);
                // 回填图标形状（颜色已统一为黑白）
                selectedShape = Math.abs(m.shape) % 2;
                shapeGroup.check(selectedShape == 1 ? R.id.shape_capsule : R.id.shape_tablet);
                updateIconPreview();
                // 回填「全屏闹钟响铃」
                androidx.appcompat.widget.SwitchCompat swLoud =
                        findViewById(R.id.sw_loud);
                if (swLoud != null) swLoud.setChecked(m.loud);
                if (m.repeatMode == 0) {
                    repeatGroup.check(R.id.repeat_daily);
                } else {
                    repeatGroup.check(R.id.repeat_weekdays);
                    for (int d = 0; d < 7; d++) {
                        dayChecks[d].setChecked((m.weekdays & (1 << d)) != 0);
                    }
                }
                findViewById(R.id.btn_delete).setVisibility(View.VISIBLE);
                break;
            }
        }
    }

    private void save() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "请输入药品名称", Toast.LENGTH_SHORT).show();
            return;
        }
        String dosage = dosageInput.getText().toString().trim();
        int hour = timePicker.getHour();
        int minute = timePicker.getMinute();

        int repeatMode = repeatGroup.getCheckedRadioButtonId() == R.id.repeat_daily ? 0 : 1;
        int weekdays = 0;
        if (repeatMode == 1) {
            for (int d = 0; d < 7; d++) {
                if (dayChecks[d].isChecked()) weekdays |= (1 << d);
            }
            if (weekdays == 0) {
                Toast.makeText(this, "请至少选择一个星期几", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        Medication m = new Medication(editingId, name, dosage, hour, minute, repeatMode, weekdays);
        m.shape = selectedShape;
        androidx.appcompat.widget.SwitchCompat swLoud = findViewById(R.id.sw_loud);
        m.loud = swLoud != null && swLoud.isChecked();
        if (editingId >= 0) {
            store.update(m);
        } else {
            store.add(m);
        }

        new AlarmScheduler(this).scheduleAll();
        WidgetUpdater.updateAll(this);
        finish();
    }

    private void delete() {
        if (editingId < 0) return;
        // 先彻底撤销这条药的闹钟与通知，再删除数据。
        // 顺序关键：数据删掉之后 id 就从列表里消失了，
        // 只靠 scheduleAll() 遍历现有列表永远撤销不到它。
        AlarmScheduler scheduler = new AlarmScheduler(this);
        scheduler.cancel(editingId);
        new Notifier(this).cancel(editingId);
        store.delete(editingId);
        scheduler.scheduleAll();
        WidgetUpdater.updateAll(this);
        finish();
    }
}
