package org.androshogi.ui.main;

import org.androshogi.R;

import org.androshogi.settings.AppSettings;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.RadioGroup;
import android.widget.Spinner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

final class AnalysisDialog {
    interface Callback {
        void onParameterSet(int time, int multiPv, ConsiderStart start, int end, boolean skip);
    }

    static void show(Context context, Callback callback) {
        LayoutInflater inflater = LayoutInflater.from(context);
        View dialogView = inflater.inflate(R.layout.dialog_engine_parameters, null);

        Spinner timeSpinner = dialogView.findViewById(R.id.consider_time_spinner);
        Spinner multiPvSpinner = dialogView.findViewById(R.id.consider_multipv_spinner);
        RadioGroup startPositionGroup = dialogView.findViewById(R.id.radio_group_start_position);

        // ResourceのarrayからSpinnerのアイテム名をコピー
        String[] displayArray = context.getResources().getStringArray(R.array.consider_time_choices);
        String[] valueArray = context.getResources().getStringArray(R.array.consider_time_values);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, displayArray);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        timeSpinner.setAdapter(adapter);
        int lastTime = AppSettings.analysisTimeMs(context);
        for (int i = 0; i < valueArray.length; i++) {
            if (Integer.parseInt(valueArray[i]) == lastTime) {
                timeSpinner.setSelection(i);
                break;
            }
        }

        String[] multiPvValues = context.getResources().getStringArray(R.array.multipv_values);
        int lastMultiPv = AppSettings.analysisMultiPv(context);
        for (int i = 0; i < multiPvValues.length; i++) {
            if (Integer.parseInt(multiPvValues[i]) == lastMultiPv) {
                multiPvSpinner.setSelection(i);
                break;
            }
        }

        // ダイアログの表示
        MaterialAlertDialogBuilder builder =
                new MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Androshogi_AlertDialog);
        builder.setTitle("棋譜検討");
        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.addView(dialogView);
        builder.setView(scroll);
        builder.setPositiveButton("OK", (dialog, which) -> {
            // Get the selected item's position
            int selectedPosition = timeSpinner.getSelectedItemPosition();

            // Map to corresponding value
            int timeValue = Integer.parseInt(valueArray[selectedPosition]);
            AppSettings.setAnalysisTimeMs(context, timeValue);
            int multiPv = Integer.parseInt(multiPvValues[multiPvSpinner.getSelectedItemPosition()]);
            AppSettings.setAnalysisMultiPv(context, multiPv);

            // Get the selected start position
            int selectedId = startPositionGroup.getCheckedRadioButtonId();
            ConsiderStart start = selectedId == R.id.radio_beginning ? ConsiderStart.BEGINNING : ConsiderStart.CURRENT;

            // Pass the parameters back using the callback
            String end = ((android.widget.EditText) dialogView.findViewById(R.id.end_ply)).getText().toString();
            boolean skip = ((android.widget.CheckBox) dialogView.findViewById(R.id.skip_analyzed)).isChecked();
            callback.onParameterSet(timeValue, multiPv, start,
                    end.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(end), skip);
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());

        builder.show();
    }

}
