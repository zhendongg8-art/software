package com.example.studyflow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.example.studyflow.ui.theme.StudyFlowTheme

class MainActivity : ComponentActivity() {
    private lateinit var model: StudyModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = ViewModelProvider(this)[StudyModel::class.java]
        setContent { StudyFlowTheme { StudyFlowApp(model) } }
    }
    override fun onStart() {
        super.onStart()
        model.learningForeground(true)
    }
    override fun onStop() {
        if (::model.isInitialized) {
            model.learningForeground(false)
            model.flushDraft()
            model.flushBoardCheckpoint()
        }
        super.onStop()
    }
}
