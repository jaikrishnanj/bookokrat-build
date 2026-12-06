package com.termux.app;
public class TermuxActivity extends android.app.Activity {
 public void onCreate(android.os.Bundle b) {
  super.onCreate(b);
  android.widget.TextView t=new android.widget.TextView(this);
  t.setText("Editor test fixture");
  setContentView(t);
 }
}
