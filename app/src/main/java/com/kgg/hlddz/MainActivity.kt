package com.kgg.hlddz

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.tv_version).text =
            "当前版本:V1.0.10, 适配欢乐斗地主V8.033.016"
    }
}
