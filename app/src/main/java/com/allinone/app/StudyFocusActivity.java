package com.allinone.app;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.allinone.app.databinding.ActivityStudyFocusBinding;
import com.allinone.app.study.PlanAdapter;
import com.allinone.app.study.PlanDialog;
import com.allinone.app.study.StudyDb;
import com.allinone.app.study.StudyPlan;
import com.allinone.app.study.StudyReminderReceiver;

import java.util.ArrayList;
import java.util.List;

/** Dashboard for the Study Focus module: streak, focus time, and study goals. */
public class StudyFocusActivity extends AppCompatActivity {

    private ActivityStudyFocusBinding binding;
    private StudyDb db;
    private PlanAdapter adapter;
    private final List<StudyPlan> plans = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        binding = ActivityStudyFocusBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.getRoot().setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });

        db = new StudyDb(this);
        StudyReminderReceiver.createChannel(this);
        requestNotificationPermission();

        binding.btnBack.setOnClickListener(v -> finish());
        binding.cardFocusTimer.setOnClickListener(v -> {
            startActivity(new Intent(this, FocusTimerActivity.class));
            overridePendingTransition(R.anim.slide_up_fade_in, android.R.anim.fade_out);
        });
        binding.cardHourGoal.setOnClickListener(v -> showHourGoalDialog());
        binding.fabAdd.setOnClickListener(v ->
            PlanDialog.show(this, db, null, (plan, isNew) -> {
                load();
                openPlan(plan.id); // jump straight in to add chapters
            }));

        adapter = new PlanAdapter(plans, p -> openPlan(p.id));
        binding.rvPlans.setLayoutManager(new LinearLayoutManager(this));
        binding.rvPlans.setNestedScrollingEnabled(false);
        binding.rvPlans.setAdapter(adapter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void openPlan(long id) {
        Intent i = new Intent(this, StudyPlanActivity.class);
        i.putExtra("plan_id", id);
        startActivity(i);
        overridePendingTransition(R.anim.slide_up_fade_in, android.R.anim.fade_out);
    }

    private void load() {
        plans.clear();
        plans.addAll(db.getAllPlans());
        adapter.notifyDataSetChanged();
        binding.tvEmptyHint.setVisibility(plans.isEmpty() ? View.VISIBLE : View.GONE);

        // Stats
        int streak = db.getStreak();
        int focus = db.getFocusMinutesToday();
        int active = 0;
        for (StudyPlan p : plans) if (!p.isComplete()) active++;

        binding.tvStreak.setText(String.valueOf(streak));
        binding.tvStreakLabel.setText(streak == 1 ? "day streak" : "day streak");
        binding.tvFocus.setText(focus >= 60 ? (focus / 60) + "h " + (focus % 60) + "m" : focus + "m");
        binding.tvActive.setText(String.valueOf(active));

        updateHourGoal(focus);

        Animation a = AnimationUtils.loadAnimation(this, R.anim.slide_up_fade_in);
        binding.rvPlans.startAnimation(a);
    }

    private float getHourGoal() {
        return getSharedPreferences("study_prefs", MODE_PRIVATE).getFloat("daily_hour_goal", 0f);
    }

    private static String fmtHours(float h) {
        return (h == Math.floor(h) ? String.valueOf((int) h) : String.valueOf(h)) + "h";
    }

    private void updateHourGoal(int focusMinutes) {
        float goal = getHourGoal();
        if (goal <= 0f) {
            binding.tvHourGoalValue.setText("Set goal");
            binding.pbHourGoal.setProgress(0);
            binding.tvHourGoalStatus.setText("Tap to set how many hours you want to study each day");
            return;
        }
        int goalMin = Math.round(goal * 60);
        binding.tvHourGoalValue.setText(fmtHours(goal) + " / day");
        binding.pbHourGoal.setProgress(Math.min(100, focusMinutes * 100 / goalMin));
        int left = goalMin - focusMinutes;
        String done = focusMinutes >= 60 ? (focusMinutes / 60) + "h " + (focusMinutes % 60) + "m" : focusMinutes + "m";
        binding.tvHourGoalStatus.setText(left <= 0
            ? done + " studied today — goal reached 🎉"
            : done + " studied · " + (left >= 60 ? (left / 60) + "h " + (left % 60) + "m" : left + "m") + " to go");
    }

    private void showHourGoalDialog() {
        android.widget.EditText et = new android.widget.EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
            | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setHint("Hours per day, e.g. 2.5");
        float cur = getHourGoal();
        if (cur > 0) et.setText(cur == Math.floor(cur) ? String.valueOf((int) cur) : String.valueOf(cur));
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(et);
        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Daily hour goal")
            .setView(box)
            .setPositiveButton("Save", (d, w) -> {
                float h = 0f;
                try { h = Float.parseFloat(et.getText().toString().trim()); } catch (Exception ignored) {}
                h = Math.max(0f, Math.min(24f, h));
                getSharedPreferences("study_prefs", MODE_PRIVATE).edit()
                    .putFloat("daily_hour_goal", h).apply();
                updateHourGoal(db.getFocusMinutesToday());
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 42);
            }
        }
    }
}
