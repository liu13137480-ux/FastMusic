package com.fastmusic.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.Paint.Align;
import android.graphics.Paint.Cap;
import android.graphics.Paint.FontMetrics;
import android.graphics.Paint.Join;
import android.graphics.Paint.Style;
import android.graphics.Path.Direction;
import android.graphics.Shader.TileMode;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.GradientDrawable.Orientation;
import android.os.SystemClock;
import android.text.TextUtils.TruncateAt;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.LinearLayout.LayoutParams;
import android.widget.SeekBar.OnSeekBarChangeListener;
import com.fastmusic.app.AudioFx;
import com.fastmusic.app.PlaybackService;
import com.fastmusic.app.Prefs;
import com.fastmusic.app.Theme;
import com.fastmusic.app.U;
import java.util.Locale;

final class FxDialog {
   private static final int BG0 = -16315364;
   private static final int BG1 = -16051152;
   private static final int BLUE = -11694849;
   private static final int CYAN = -10823425;
   private static final int PINK = -41008;
   private static final int PURPLE = -7706369;

   private static void addChips(Context var0, LinearLayout var1, String[] var2, int var3) {
      LinearLayout var5 = new LinearLayout(var0);
      var5.setOrientation(0);
      LayoutParams var6 = new LayoutParams(-1, -2);
      var6.topMargin = U.dpi(var0, 8.0F);

      for(int var4 = 0; var4 < var2.length; ++var4) {
         StringBuilder var7 = new StringBuilder();
         var7.append("• ");
         var7.append(var2[var4]);
         TextView var8 = tv(var0, var7.toString(), 8.8F, U.alpha(var3, 230), true);
         var8.setGravity(17);
         var8.setSingleLine(true);
         var8.setPadding(U.dpi(var0, 4.0F), U.dpi(var0, 5.0F), U.dpi(var0, 4.0F), U.dpi(var0, 5.0F));
         var8.setBackground(U.roundBg(U.alpha(var3, 22), U.dp(var0, 9.0F), U.alpha(var3, 70), 1.0F));
         LayoutParams var9 = new LayoutParams(0, -2, 1.0F);
         if(var4 > 0) {
            var9.leftMargin = U.dpi(var0, 5.0F);
         }

         var5.addView(var8, var9);
      }

      var1.addView(var5, var6);
   }

   private static View buildCompPanel(Context var0, final Prefs var1, final Runnable var2, final Runnable var3) {
      ScrollView var6 = new ScrollView(var0);
      var6.setVerticalScrollBarEnabled(false);
      LinearLayout var4 = new LinearLayout(var0);
      var4.setOrientation(1);
      var4.setPadding(U.dpi(var0, 12.0F), U.dpi(var0, 10.0F), U.dpi(var0, 12.0F), U.dpi(var0, 10.0F));
      var4.setBackground(U.roundBg(318767103, U.dp(var0, 15.0F), 613050623, 1.0F));
      var6.addView(var4, new android.view.ViewGroup.LayoutParams(-1, -2));
      final boolean[] var5 = new boolean[]{var1.fxCompOn()};
      final TextView[] var7 = new TextView[1];
      var4.addView(moduleHeader(var0, 2, "压限器 Compressor", "动态压缩 · 限幅保护 · 响度提升", -7706369, var5, -7706369, new Runnable() {
         final Prefs val$prefs = var1;
         final Runnable val$refreshService = var2;
         final Runnable val$refreshTabs = var3;
         final boolean[] val$state = var5;

         public void run() {
            this.val$prefs.setFxCompOn(this.val$state[0]);
            this.val$refreshService.run();
            this.val$refreshTabs.run();
         }
      }, var7), new LayoutParams(-1, -2));
      LinearLayout var8 = new LinearLayout(var0);
      var8.setGravity(16);
      LayoutParams var10 = new LayoutParams(-1, -2);
      var10.topMargin = U.dpi(var0, 4.0F);
      var8.addView(tv(var0, "压缩强度", 10.5F, -3153665, true));
      SeekBar var9 = new SeekBar(var0);
      var9.setMax(30);
      var9.setProgress(Math.max(0, Math.min(30, var1.fxCompThreshold() + 30)));
      var9.setPadding(U.dpi(var0, 7.0F), 0, U.dpi(var0, 7.0F), 0);
      tintSeek(var9, -7706369);
      LayoutParams var11 = new LayoutParams(0, U.dpi(var0, 30.0F), 1.0F);
      var11.leftMargin = U.dpi(var0, 8.0F);
      var11.rightMargin = U.dpi(var0, 8.0F);
      var8.addView(var9, var11);
      StringBuilder var12 = new StringBuilder();
      var12.append(var1.fxCompThreshold());
      var12.append(" dB");
      final TextView var13 = tv(var0, var12.toString(), 11.0F, -4609793, true);
      var13.setGravity(5);
      var13.setMinWidth(U.dpi(var0, 52.0F));
      var8.addView(var13);
      var4.addView(var8, var10);
      var9.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
         final Prefs val$prefs = var1;
         final Runnable val$refreshService = var2;
         final Runnable val$refreshTabs = var3;
         final boolean[] val$state = var5;
         final TextView[] val$toggle = var7;
         final TextView val$tv1 = var13;

         public void onProgressChanged(SeekBar var1, int var2, boolean var3) {
            var2 -= 30;
            TextView var4 = this.val$tv1;
            StringBuilder var5 = new StringBuilder();
            var5.append(var2);
            var5.append(" dB");
            var4.setText(var5.toString());
            if(var3) {
               this.val$prefs.setFxCompThreshold(var2);
               boolean[] var6 = this.val$state;
               if(!var6[0]) {
                  var6[0] = true;
                  this.val$prefs.setFxCompOn(true);
                  FxDialog.styleToggle(this.val$toggle[0], true, -7706369);
               }

               this.val$refreshTabs.run();
            }

         }

         public void onStartTrackingTouch(SeekBar var1) {
         }

         public void onStopTrackingTouch(SeekBar var1) {
            this.val$prefs.setFxCompThreshold(var1.getProgress() - 30);
            this.val$refreshService.run();
         }
      });
      return var6;
   }

   private static View buildMaxPanel(Context var0, final Prefs var1, final Runnable var2, final Runnable var3) {
      ScrollView var6 = new ScrollView(var0);
      var6.setVerticalScrollBarEnabled(false);
      LinearLayout var4 = new LinearLayout(var0);
      var4.setOrientation(1);
      var4.setPadding(U.dpi(var0, 12.0F), U.dpi(var0, 10.0F), U.dpi(var0, 12.0F), U.dpi(var0, 10.0F));
      var4.setBackground(U.roundBg(318767103, U.dp(var0, 15.0F), 620745343, 1.0F));
      var6.addView(var4, new android.view.ViewGroup.LayoutParams(-1, -2));
      final boolean[] var5 = new boolean[]{var1.fxMaxOn()};
      final TextView[] var7 = new TextView[1];
      var4.addView(moduleHeader(var0, 0, "MAX Audio 音乐厅氛围", "空间声场 · 大厅残响 · 低音增强", -11649, var5, -11649, new Runnable() {
         final Prefs val$prefs = var1;
         final Runnable val$refreshService = var2;
         final Runnable val$refreshTabs = var3;
         final boolean[] val$state = var5;

         public void run() {
            this.val$prefs.setFxMaxOn(this.val$state[0]);
            this.val$refreshService.run();
            this.val$refreshTabs.run();
         }
      }, var7), new LayoutParams(-1, -2));
      LinearLayout var9 = new LinearLayout(var0);
      var9.setGravity(16);
      LayoutParams var8 = new LayoutParams(-1, -2);
      var8.topMargin = U.dpi(var0, 4.0F);
      var9.addView(tv(var0, "氛围强度", 10.5F, -3153665, true));
      SeekBar var10 = new SeekBar(var0);
      var10.setMax(100);
      var10.setProgress(var1.fxMaxLevel());
      var10.setPadding(U.dpi(var0, 7.0F), 0, U.dpi(var0, 7.0F), 0);
      tintSeek(var10, -11649);
      LayoutParams var11 = new LayoutParams(0, U.dpi(var0, 30.0F), 1.0F);
      var11.leftMargin = U.dpi(var0, 8.0F);
      var11.rightMargin = U.dpi(var0, 8.0F);
      var9.addView(var10, var11);
      StringBuilder var12 = new StringBuilder();
      var12.append(var1.fxMaxLevel());
      var12.append("%");
      final TextView var13 = tv(var0, var12.toString(), 11.0F, -11649, true);
      var13.setGravity(5);
      var13.setMinWidth(U.dpi(var0, 42.0F));
      var9.addView(var13);
      var4.addView(var9, var8);
      var10.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
         final Prefs val$prefs = var1;
         final Runnable val$refreshService = var2;
         final Runnable val$refreshTabs = var3;
         final boolean[] val$state = var5;
         final TextView[] val$toggle = var7;
         final TextView val$val = var13;

         public void onProgressChanged(SeekBar var1, int var2, boolean var3) {
            TextView var4 = this.val$val;
            StringBuilder var5 = new StringBuilder();
            var5.append(var2);
            var5.append("%");
            var4.setText(var5.toString());
            if(var3) {
               this.val$prefs.setFxMaxLevel(var2);
               boolean[] var6 = this.val$state;
               if(!var6[0]) {
                  var6[0] = true;
                  this.val$prefs.setFxMaxOn(true);
                  FxDialog.styleToggle(this.val$toggle[0], true, -11649);
               }

               this.val$refreshTabs.run();
            }

         }

         public void onStartTrackingTouch(SeekBar var1) {
         }

         public void onStopTrackingTouch(SeekBar var1) {
            this.val$prefs.setFxMaxLevel(var1.getProgress());
            this.val$refreshService.run();
         }
      });
      return var6;
   }

   private static View buildModuleStrip(final Context var0, final Prefs var1, final Runnable var2, final Runnable[] var3) {
      LinearLayout var13 = new LinearLayout(var0);
      var13.setOrientation(0);
      final int[] var11 = new int[]{-11649, -10823425, -7706369};
      String[] var8 = new String[]{"MAX Audio", "V3 混响", "压限器"};
      final LinearLayout[] var7 = new LinearLayout[3];
      final FxDialog.ModuleIconView[] var9 = new FxDialog.ModuleIconView[3];
      final TextView[] var10 = new TextView[3];
      final TextView[] var12 = new TextView[3];
      final SeekBar[] var14 = new SeekBar[3];

      for(int var4 = 0; var4 < 3; ++var4) {
         final int idx = var4;
         final int var6 = var11[idx];
         LinearLayout var19 = new LinearLayout(var0);
         var19.setOrientation(1);
         var19.setPadding(U.dpi(var0, 8.0F), U.dpi(var0, 5.0F), U.dpi(var0, 8.0F), U.dpi(var0, 3.0F));
         LayoutParams var18 = new LayoutParams(0, -2, 1.0F);
         if(idx > 0) {
            var18.leftMargin = U.dpi(var0, 5.0F);
         }

         LinearLayout var16 = new LinearLayout(var0);
         var16.setOrientation(0);
         var16.setGravity(16);
         var16.setClickable(true);
         var16.setPadding(0, U.dpi(var0, 2.0F), 0, U.dpi(var0, 2.0F));
         FxDialog.ModuleIconView var17 = new FxDialog.ModuleIconView(var0, (new int[]{0, 1, 2})[idx]);
         var17.setTint(var6);
         var16.addView(var17, new LayoutParams(U.dpi(var0, 16.0F), U.dpi(var0, 16.0F)));
         TextView var15 = tv(var0, var8[idx], 9.8F, -1, true);
         var15.setSingleLine(true);
         var15.setEllipsize(TruncateAt.END);
         LayoutParams var20 = new LayoutParams(0, -2, 1.0F);
         var20.leftMargin = U.dpi(var0, 4.0F);
         var16.addView(var15, var20);
         TextView var21 = tv(var0, "", 9.0F, var6, true);
         var21.setSingleLine(true);
         var21.setGravity(5);
         var16.addView(var21);
         var19.addView(var16, new LayoutParams(-1, -2));
         SeekBar var23 = new SeekBar(var0);
         var23.setPadding(U.dpi(var0, 7.0F), 0, U.dpi(var0, 7.0F), 0);
         tintSeek(var23, var6);
         byte var5;
         if(idx == 2) {
            var5 = 30;
         } else {
            var5 = 100;
         }

         var23.setMax(var5);
         var19.addView(var23, new LayoutParams(-1, U.dpi(var0, 23.0F)));
         var7[idx] = var19;
         var9[idx] = var17;
         var10[idx] = var15;
         var12[idx] = var21;
         var14[idx] = var23;
         var16.setOnClickListener(new OnClickListener() {
            final int modIdx = idx;
            final Runnable[] val$outRefresh = var3;
            final Prefs val$prefs = var1;
            final Runnable val$refreshService = var2;

            public void onClick(View var1) {
               int var2 = this.modIdx;
               Prefs var3;
               if(var2 == 0) {
                  var3 = this.val$prefs;
                  var3.setFxMaxOn(true ^ var3.fxMaxOn());
               } else if(var2 == 1) {
                  var3 = this.val$prefs;
                  var3.setFxReverbV3On(true ^ var3.fxReverbV3On());
               } else {
                  var3 = this.val$prefs;
                  var3.setFxCompOn(true ^ var3.fxCompOn());
               }

               Runnable var4 = this.val$outRefresh[0];
               if(var4 != null) {
                  var4.run();
               }

               this.val$refreshService.run();
            }
         });
         var23.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
            final int val$accent = var6;
            final LinearLayout[] val$boxes = var7;
            final Context val$ctx = var0;
            final FxDialog.ModuleIconView[] val$icons = var9;
            final int modIdx = idx;
            final TextView[] val$names = var10;
            final Prefs val$prefs = var1;
            final Runnable val$refreshService = var2;
            final TextView[] val$vals = var12;

            public void onProgressChanged(SeekBar var1, int var2, boolean var3) {
               int var4;
               label33: {
                  var4 = this.modIdx;
                  TextView[] var6;
                  TextView var7;
                  byte var10;
                  if(var4 == 0) {
                     var6 = this.val$vals;
                     var10 = 0;
                     var7 = var6[0];
                  } else {
                     if(var4 == 1) {
                        FxDialog.valShow(this.val$vals[1], true, var2, 1);
                        break label33;
                     }

                     var6 = this.val$vals;
                     var10 = 2;
                     var7 = var6[2];
                  }

                  FxDialog.valShow(var7, true, var2, var10);
               }

               if(var3) {
                  var4 = this.modIdx;
                  if(var4 == 0) {
                     this.val$prefs.setFxMaxLevel(var2);
                     if(!this.val$prefs.fxMaxOn()) {
                        this.val$prefs.setFxMaxOn(true);
                     }
                  } else if(var4 == 1) {
                     this.val$prefs.setFxReverbV3Level(var2);
                     if(!this.val$prefs.fxReverbV3On()) {
                        this.val$prefs.setFxReverbV3On(true);
                     }
                  } else {
                     this.val$prefs.setFxCompThreshold(var2 - 30);
                     Prefs var8 = this.val$prefs;
                     var8.setFxCompRatioTenths(Math.max(40, var8.fxCompRatioTenths()));
                     if(!this.val$prefs.fxCompOn()) {
                        this.val$prefs.setFxCompOn(true);
                     }
                  }

                  Context var9 = this.val$ctx;
                  LinearLayout[] var5 = this.val$boxes;
                  var2 = this.modIdx;
                  FxDialog.styleModuleBox(var9, var5[var2], this.val$icons[var2], this.val$names[var2], this.val$accent, true);
               }
            }

            public void onStartTrackingTouch(SeekBar var1) {
            }

            public void onStopTrackingTouch(SeekBar var1) {
               this.val$refreshService.run();
            }
         });
         var13.addView(var19, var18);
      }

      Runnable var22 = new Runnable() {
         final int[] val$accents = var11;
         final SeekBar[] val$bars = var14;
         final LinearLayout[] val$boxes = var7;
         final Context val$ctx = var0;
         final FxDialog.ModuleIconView[] val$icons = var9;
         final TextView[] val$names = var10;
         final Prefs val$prefs = var1;
         final TextView[] val$vals = var12;

         public void run() {
            boolean var6 = this.val$prefs.fxMaxOn();
            boolean var5 = this.val$prefs.fxReverbV3On();
            boolean var4 = this.val$prefs.fxCompOn();
            int var1 = this.val$prefs.fxMaxLevel();
            int var3 = this.val$prefs.fxReverbV3Level();
            int var2 = Math.max(0, Math.min(30, this.val$prefs.fxCompThreshold() + 30));
            FxDialog.styleModuleBox(this.val$ctx, this.val$boxes[0], this.val$icons[0], this.val$names[0], this.val$accents[0], var6);
            FxDialog.styleModuleBox(this.val$ctx, this.val$boxes[1], this.val$icons[1], this.val$names[1], this.val$accents[1], var5);
            FxDialog.styleModuleBox(this.val$ctx, this.val$boxes[2], this.val$icons[2], this.val$names[2], this.val$accents[2], var4);
            this.val$bars[0].setProgress(var1);
            this.val$bars[1].setProgress(var3);
            this.val$bars[2].setProgress(var2);
            FxDialog.valShow(this.val$vals[0], var6, var1, 0);
            FxDialog.valShow(this.val$vals[1], var5, var3, 1);
            FxDialog.valShow(this.val$vals[2], var4, var2, 2);
         }
      };
      var3[0] = var22;
      var22.run();
      return var13;
   }

   private static View buildReverbPanel(Context var0, final Prefs var1, final Runnable var2, final Runnable var3) {
      ScrollView var6 = new ScrollView(var0);
      var6.setVerticalScrollBarEnabled(false);
      LinearLayout var10 = new LinearLayout(var0);
      var10.setOrientation(1);
      var10.setPadding(U.dpi(var0, 12.0F), U.dpi(var0, 10.0F), U.dpi(var0, 12.0F), U.dpi(var0, 10.0F));
      var10.setBackground(U.roundBg(318767103, U.dp(var0, 15.0F), 612362239, 1.0F));
      var6.addView(var10, new android.view.ViewGroup.LayoutParams(-1, -2));
      final boolean[] var5 = new boolean[]{var1.fxReverbV3On()};
      final TextView[] var7 = new TextView[1];
      var10.addView(moduleHeader(var0, 1, "V3 混响", "板式 / 空间混响 · 明亮尾音", -10823425, var5, -10823425, new Runnable() {
         final Prefs val$prefs = var1;
         final Runnable val$refreshService = var2;
         final Runnable val$refreshTabs = var3;
         final boolean[] val$state = var5;

         public void run() {
            this.val$prefs.setFxReverbV3On(this.val$state[0]);
            this.val$refreshService.run();
            this.val$refreshTabs.run();
         }
      }, var7), new LayoutParams(-1, -2));
      LinearLayout var4 = new LinearLayout(var0);
      var4.setGravity(16);
      LayoutParams var9 = new LayoutParams(-1, -2);
      var9.topMargin = U.dpi(var0, 4.0F);
      var4.addView(tv(var0, "混响强度", 10.5F, -3153665, true));
      SeekBar var8 = new SeekBar(var0);
      var8.setMax(100);
      var8.setProgress(var1.fxReverbV3Level());
      var8.setPadding(U.dpi(var0, 7.0F), 0, U.dpi(var0, 7.0F), 0);
      tintSeek(var8, -10823425);
      LayoutParams var11 = new LayoutParams(0, U.dpi(var0, 30.0F), 1.0F);
      var11.leftMargin = U.dpi(var0, 8.0F);
      var11.rightMargin = U.dpi(var0, 8.0F);
      var4.addView(var8, var11);
      StringBuilder var12 = new StringBuilder();
      var12.append(var1.fxReverbV3Level());
      var12.append("%");
      final TextView var13 = tv(var0, var12.toString(), 11.0F, -10823425, true);
      var13.setGravity(5);
      var13.setMinWidth(U.dpi(var0, 42.0F));
      var4.addView(var13);
      var10.addView(var4, var9);
      var8.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
         final Prefs val$prefs = var1;
         final Runnable val$refreshService = var2;
         final Runnable val$refreshTabs = var3;
         final boolean[] val$state = var5;
         final TextView[] val$toggle = var7;
         final TextView val$val = var13;

         public void onProgressChanged(SeekBar var1, int var2, boolean var3) {
            TextView var5 = this.val$val;
            StringBuilder var4 = new StringBuilder();
            var4.append(var2);
            var4.append("%");
            var5.setText(var4.toString());
            if(var3) {
               this.val$prefs.setFxReverbV3Level(var2);
               boolean[] var6 = this.val$state;
               if(!var6[0]) {
                  var6[0] = true;
                  this.val$prefs.setFxReverbV3On(true);
                  FxDialog.styleToggle(this.val$toggle[0], true, -10823425);
               }

               this.val$refreshTabs.run();
            }

         }

         public void onStartTrackingTouch(SeekBar var1) {
         }

         public void onStopTrackingTouch(SeekBar var1) {
            this.val$prefs.setFxReverbV3Level(var1.getProgress());
            this.val$refreshService.run();
         }
      });
      return var6;
   }

   private static String fmtDb(int var0) {
      return var0 == 0?"0.0 dB":String.format(Locale.US, "%+.1f dB", new Object[]{Float.valueOf((float)var0 / 10.0F)});
   }

   private static String fmtRatio(float var0) {
      return String.format(Locale.US, "%.1f : 1", new Object[]{Float.valueOf(var0)});
   }

   private static LinearLayout moduleHeader(Context var0, int var1, String var2, String var3, int var4, final boolean[] var5, final int var6, final Runnable var7, TextView[] var8) {
      LinearLayout var9 = new LinearLayout(var0);
      var9.setOrientation(0);
      var9.setGravity(16);
      FrameLayout var11 = new FrameLayout(var0);
      var11.setBackground(U.oval(U.alpha(var4, 30), 0.0F, U.alpha(var4, 90), 1.0F));
      FxDialog.ModuleIconView var10 = new FxDialog.ModuleIconView(var0, var1);
      var10.setTint(var4);
      var11.addView(var10, new android.widget.FrameLayout.LayoutParams(U.dpi(var0, 26.0F), U.dpi(var0, 26.0F), 17));
      var9.addView(var11, new LayoutParams(U.dpi(var0, 42.0F), U.dpi(var0, 42.0F)));
      LinearLayout var14 = new LinearLayout(var0);
      var14.setOrientation(1);
      LayoutParams var13 = new LayoutParams(0, -2, 1.0F);
      var13.leftMargin = U.dpi(var0, 10.0F);
      final TextView var12 = tv(var0, var2, 14.5F, -1, true);
      var12.setSingleLine(true);
      var14.addView(var12);
      TextView var15 = tv(var0, var3, 8.4F, -5653536, false);
      var15.setSingleLine(true);
      var14.addView(var15);
      var9.addView(var14, var13);
      final TextView var16 = tv(var0, "", 10.5F, -1, true);
      var16.setGravity(17);
      var16.setPadding(U.dpi(var0, 10.0F), U.dpi(var0, 5.0F), U.dpi(var0, 10.0F), U.dpi(var0, 5.0F));
      styleToggle(var16, var5[0], var6);
      var16.setOnClickListener(new OnClickListener() {
         final int val$onColor = var6;
         final Runnable val$onToggle = var7;
         final boolean[] val$state = var5;
         final TextView val$tg = var16;

         public void onClick(View var1) {
            boolean[] var3 = this.val$state;
            boolean var2 = var3[0] ^ true;
            var3[0] = var2;
            FxDialog.styleToggle(this.val$tg, var2, this.val$onColor);
            Runnable var4 = this.val$onToggle;
            if(var4 != null) {
               var4.run();
            }

         }
      });
      var9.addView(var16);
      if(var8 != null && var8.length > 0) {
         var8[0] = var16;
      }

      return var9;
   }

   static void show(final FrameLayout host, Theme theme, final Prefs prefs, final PlaybackService svc, final Runnable onChanged) {
      if(host == null || prefs == null) {
         return;
      }
      View existing = host.findViewWithTag("fxDialog");
      if(existing != null) {
         host.removeView(existing);
      }
      final Context context = host.getContext();
      final FrameLayout overlay = new FrameLayout(context);
      overlay.setTag("fxDialog");
      overlay.setClickable(true);
      View dim = new View(context);
      dim.setBackgroundColor(-502921196);
      dim.setOnClickListener(new OnClickListener() {
         public void onClick(View v) {
            host.removeView(overlay);
         }
      });
      overlay.addView(dim, new FrameLayout.LayoutParams(-1, -1));
      int wPx = host.getResources().getDisplayMetrics().widthPixels;
      int hPx = host.getResources().getDisplayMetrics().heightPixels;
      final boolean landscape = wPx > hPx;
      LinearLayout panel = new LinearLayout(context);
      panel.setOrientation(1);
      GradientDrawable panelBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{-16117197, -16117982, -15004106});
      panelBg.setCornerRadius(U.dp(context, 22.0F));
      panelBg.setStroke(Math.max(1, U.dpi(context, 1.0F)), 1090519039);
      panel.setBackground(panelBg);
      U.elev(panel, U.dp(context, 26.0F));
      panel.setPadding(U.dpi(context, 16.0F), U.dpi(context, 11.0F), U.dpi(context, 16.0F), U.dpi(context, 9.0F));
      panel.setClickable(true);
      FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(Math.min(U.dpi(context, 760.0F), (int)((float)wPx * 0.9F)), (int)((float)hPx * 0.92F));
      panelLp.gravity = 17;
      overlay.addView(panel, panelLp);

      LinearLayout header = new LinearLayout(context);
      header.setOrientation(0);
      header.setGravity(16);
      LinearLayout titleBox = new LinearLayout(context);
      titleBox.setOrientation(1);
      TextView titleTag = tv(context, "SALT PLAYER · AUDIOFX 2.0", 9.5F, -7350017, true);
      titleTag.setLetterSpacing(0.16F);
      titleBox.addView(titleTag);
      TextView titleMain = tv(context, "专业音效", 17.5F, -1, true);
      titleMain.setLetterSpacing(0.06F);
      titleBox.addView(titleMain);
      header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1.0F));
      final TextView resetBtn = tv(context, "重 置", 11.0F, -3152129, true);
      resetBtn.setGravity(17);
      resetBtn.setPadding(U.dpi(context, 14.0F), U.dpi(context, 6.0F), U.dpi(context, 14.0F), U.dpi(context, 6.0F));
      resetBtn.setBackground(U.roundBg(587202559, U.dp(context, 14.0F), 872415231, 1.0F));
      header.addView(resetBtn);
      TextView closeBtn = tv(context, "×", 20.0F, -1, false);
      closeBtn.setGravity(17);
      closeBtn.setBackground(U.oval(587202559, U.dp(context, 16.0F), 872415231, 1.0F));
      LayoutParams closeLp = new LayoutParams(U.dpi(context, 32.0F), U.dpi(context, 32.0F));
      closeLp.leftMargin = U.dpi(context, 8.0F);
      header.addView(closeBtn, closeLp);
      closeBtn.setOnClickListener(new OnClickListener() {
         public void onClick(View v) {
            host.removeView(overlay);
         }
      });
      panel.addView(header, new LinearLayout.LayoutParams(-1, -2));

      final Runnable[] svcProxy = new Runnable[1];
      final Runnable[] stripSync = new Runnable[1];
      final Runnable[] uiSync = new Runnable[1];
      View strip = buildModuleStrip(context, prefs, new Runnable() {
         public void run() {
            Runnable r = svcProxy[0];
            if(r != null) {
               r.run();
            }
         }
      }, stripSync);
      LayoutParams stripLp = new LayoutParams(-1, -2);
      stripLp.topMargin = U.dpi(context, 7.0F);
      panel.addView(strip, stripLp);

      FrameLayout body = new FrameLayout(context);
      LayoutParams bodyLp = new LayoutParams(-1, 0, 1.0F);
      bodyLp.topMargin = U.dpi(context, 4.0F);
      panel.addView(body, bodyLp);
      LinearLayout bodyInner = new LinearLayout(context);
      bodyInner.setOrientation(1);
      body.addView(bodyInner, new FrameLayout.LayoutParams(-1, -1));

      final FrameLayout curveBox = new FrameLayout(context);
      final CurveView curve = new CurveView(context);
      curveBox.addView(curve, new FrameLayout.LayoutParams(-1, -1));
      LinearLayout presetInfo = new LinearLayout(context);
      presetInfo.setOrientation(1);
      presetInfo.setGravity(1);
      final TextView presetName = tv(context, "", 21.0F, -1, true);
      presetName.setGravity(17);
      presetName.setSingleLine(true);
      presetName.setShadowLayer(U.dp(context, 8.0F), 0.0F, U.dp(context, 2.0F), -1439007745);
      presetInfo.addView(presetName, new LinearLayout.LayoutParams(-2, -2));
      final TextView presetSub = tv(context, "", 10.0F, -4598017, false);
      presetSub.setGravity(17);
      presetSub.setSingleLine(true);
      LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
      subLp.topMargin = U.dpi(context, 2.0F);
      presetInfo.addView(presetSub, subLp);
      FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(-2, -2);
      infoLp.gravity = 17;
      infoLp.topMargin = -U.dpi(context, 6.0F);
      curveBox.addView(presetInfo, infoLp);
      final TextView preampTop = tv(context, "PREAMP 0.0 dB", 9.0F, -8463361, true);
      preampTop.setLetterSpacing(0.08F);
      FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-2, -2);
      topLp.gravity = 53;
      topLp.topMargin = U.dpi(context, 9.0F);
      topLp.rightMargin = U.dpi(context, 11.0F);
      curveBox.addView(preampTop, topLp);
      LayoutParams curveLp = new LayoutParams(-1, U.dpi(context, landscape ? 128.0F : 112.0F));
      curveLp.topMargin = U.dpi(context, 4.0F);
      bodyInner.addView(curveBox, curveLp);

      LinearLayout preampRow = new LinearLayout(context);
      preampRow.setOrientation(0);
      preampRow.setGravity(16);
      preampRow.addView(tv(context, "预放大 PREAMP", 9.5F, -6309656, true));
      final SeekBar preBar = new SeekBar(context);
      preBar.setMax(120);
      preBar.setProgress(prefs.fxPreampTenths() + 60);
      preBar.setPadding(U.dpi(context, 7.0F), 0, U.dpi(context, 7.0F), 0);
      tintSeek(preBar, CYAN);
      LayoutParams barLp = new LinearLayout.LayoutParams(0, U.dpi(context, 26.0F), 1.0F);
      barLp.leftMargin = U.dpi(context, 8.0F);
      barLp.rightMargin = U.dpi(context, 8.0F);
      preampRow.addView(preBar, barLp);
      final TextView preVal = tv(context, fmtDb(prefs.fxPreampTenths()), 10.5F, CYAN, true);
      preVal.setGravity(5);
      preVal.setMinWidth(U.dpi(context, 52.0F));
      preampRow.addView(preVal);
      bodyInner.addView(preampRow, new LinearLayout.LayoutParams(-1, -2));

      LinearLayout split = new LinearLayout(context);
      split.setOrientation(landscape ? 0 : 1);
      LayoutParams splitLp = new LinearLayout.LayoutParams(-1, 0, 1.0F);
      splitLp.topMargin = U.dpi(context, 4.0F);
      bodyInner.addView(split, splitLp);

      LinearLayout eqCard = new LinearLayout(context);
      eqCard.setOrientation(1);
      eqCard.setPadding(U.dpi(context, 10.0F), U.dpi(context, 7.0F), U.dpi(context, 10.0F), U.dpi(context, 5.0F));
      eqCard.setBackground(U.roundBg(352321535, U.dp(context, 13.0F), 654311423, 1.0F));
      LinearLayout eqHead = new LinearLayout(context);
      eqHead.setGravity(16);
      eqHead.addView(tv(context, "10 段专业均衡器", 11.5F, -1, true), new LinearLayout.LayoutParams(0, -2, 1.0F));
      eqHead.addView(tv(context, "±12 dB", 9.0F, -7358209, false));
      eqCard.addView(eqHead);
      final float[] initGains = AudioFx.gainsFor(prefs);
      final float[] currentGains = new float[10];
      System.arraycopy(initGains, 0, currentGains, 0, Math.min(10, initGains.length));
      final EqView eqView = new EqView(context);
      eqView.setGains(initGains);
      eqCard.addView(eqView, new LinearLayout.LayoutParams(-1, 0, 1.0F));
      TextView eqHint = tv(context, "上下拖动圆点，自动切换「自定义 Custom」", 8.8F, -7628094, false);
      eqHint.setGravity(17);
      eqCard.addView(eqHint);
      LayoutParams eqLp;
      if(landscape) {
         eqLp = new LinearLayout.LayoutParams(0, -1, 0.95F);
         ((LinearLayout.LayoutParams)eqLp).rightMargin = U.dpi(context, 8.0F);
      } else {
         eqLp = new LinearLayout.LayoutParams(-1, U.dpi(context, 158.0F));
      }
      split.addView(eqCard, eqLp);

      LinearLayout presetCard = new LinearLayout(context);
      presetCard.setOrientation(1);
      presetCard.setPadding(U.dpi(context, 9.0F), U.dpi(context, 7.0F), U.dpi(context, 6.0F), U.dpi(context, 3.0F));
      presetCard.setBackground(U.roundBg(285212671, U.dp(context, 13.0F), 587202559, 1.0F));
      LinearLayout presetHead = new LinearLayout(context);
      presetHead.setGravity(16);
      presetHead.addView(tv(context, "音效预设", 11.5F, -1, true), new LinearLayout.LayoutParams(0, -2, 1.0F));
      presetHead.addView(tv(context, AudioFx.count() + " 种 · 实时生效", 8.8F, -7358209, false));
      LayoutParams presHeadLp = new LinearLayout.LayoutParams(-1, -2);
      presHeadLp.bottomMargin = U.dpi(context, 3.0F);
      presetCard.addView(presetHead, presHeadLp);
      ScrollView presetScroll = new ScrollView(context);
      presetScroll.setVerticalScrollBarEnabled(false);
      final LinearLayout presetList = new LinearLayout(context);
      presetList.setOrientation(1);
      presetScroll.addView(presetList, new android.view.ViewGroup.LayoutParams(-1, -2));
      presetCard.addView(presetScroll, new LinearLayout.LayoutParams(-1, 0, 1.0F));
      LayoutParams presLp = landscape ? new LinearLayout.LayoutParams(0, -1, 1.05F) : new LinearLayout.LayoutParams(-1, 0, 1.0F);
      split.addView(presetCard, presLp);

      final View[] rowBg = new View[AudioFx.count()];
      final TextView[] rowName = new TextView[AudioFx.count()];
      final TextView[] rowSub = new TextView[AudioFx.count()];
      final TextView[] rowCheck = new TextView[AudioFx.count()];
      final PresetSelector[] selectorRef = new PresetSelector[1];
      for(int i = 0; i < AudioFx.count(); ++i) {
         final int idx = i;
         AudioFx.Preset preset = AudioFx.PRESETS[idx];
         LinearLayout row = new LinearLayout(context);
         row.setOrientation(0);
         row.setGravity(16);
         row.setPadding(U.dpi(context, 9.0F), U.dpi(context, 6.0F), U.dpi(context, 8.0F), U.dpi(context, 6.0F));
         row.setClickable(true);
         rowBg[idx] = row;
         BrandIconView icon = new BrandIconView(context, idx);
         LayoutParams iconLp = new LinearLayout.LayoutParams(U.dpi(context, 22.0F), U.dpi(context, 22.0F));
         iconLp.rightMargin = U.dpi(context, 7.0F);
         row.addView(icon, iconLp);
         LinearLayout texts = new LinearLayout(context);
         texts.setOrientation(1);
         TextView nameTv = tv(context, preset.name, 12.8F, -1, true);
         nameTv.setSingleLine(true);
         texts.addView(nameTv);
         TextView subTv = tv(context, preset.sub, 8.8F, -7362860, false);
         subTv.setSingleLine(true);
         texts.addView(subTv);
         rowName[idx] = nameTv;
         rowSub[idx] = subTv;
         row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1.0F));
         TextView check = tv(context, "✓", 12.5F, CYAN, true);
         check.setVisibility(4);
         rowCheck[idx] = check;
         row.addView(check);
         row.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
               PresetSelector ps = selectorRef[0];
               if(ps != null) {
                  ps.select(idx, true);
               }
            }
         });
         LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
         ((LinearLayout.LayoutParams)rowLp).bottomMargin = U.dpi(context, 3.0F);
         presetList.addView(row, rowLp);
      }

      LinearLayout footer = new LinearLayout(context);
      footer.setGravity(16);
      TextView footerTag = tv(context, "▥  AUDIOFX", 9.5F, CYAN, true);
      footerTag.setLetterSpacing(0.08F);
      footer.addView(footerTag, new LinearLayout.LayoutParams(0, -2, 1.0F));
      footer.addView(tv(context, "V4 Eq/Bass/Surround · MAX Audio · V3 Reverb · Compressor", 8.5F, -9271628, false));
      LayoutParams footerLp = new LayoutParams(-1, -2);
      footerLp.topMargin = U.dpi(context, 4.0F);
      bodyInner.addView(footer, footerLp);

      svcProxy[0] = new Runnable() {
         public void run() {
            if(svc != null) {
               svc.refreshFx();
            }
            if(onChanged != null) {
               onChanged.run();
            }
         }
      };

      uiSync[0] = new Runnable() {
         public void run() {
            int fxPreset = prefs.fxPreset();
            AudioFx.Preset preset = AudioFx.PRESETS[Math.max(0, Math.min(AudioFx.count() - 1, fxPreset))];
            presetName.setText(preset.name);
            presetSub.setText(preset.sub);
            float[] gains = AudioFx.gainsFor(prefs);
            curve.setGains(gains);
            eqView.setGains(gains);
            for(int i = 0; i < rowBg.length; ++i) {
               boolean z = i == fxPreset;
               if(z) {
                  GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{U.alpha(CYAN, 74), 441289983, 1052696});
                  gd.setCornerRadius(U.dp(context, 10.0F));
                  gd.setStroke(Math.max(1, U.dpi(context, 1.0F)), U.alpha(CYAN, 150));
                  rowBg[i].setBackground(gd);
                  rowName[i].setTextColor(-1);
                  rowSub[i].setTextColor(-4198401);
               } else {
                  rowBg[i].setBackground(U.roundBg(150994943, U.dp(context, 10.0F)));
                  rowName[i].setTextColor(-1445633);
                  rowSub[i].setTextColor(-7362860);
               }
               rowCheck[i].setVisibility(z ? 0 : 4);
            }
            preBar.setProgress(prefs.fxPreampTenths() + 60);
            preVal.setText(fmtDb(prefs.fxPreampTenths()));
            preampTop.setText("PREAMP " + fmtDb(prefs.fxPreampTenths()));
         }
      };

      preBar.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
         public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
            String text = fmtDb(progress - 60);
            preVal.setText(text);
            preampTop.setText("PREAMP " + text);
         }
         public void onStartTrackingTouch(SeekBar sb) {
         }
         public void onStopTrackingTouch(SeekBar sb) {
            prefs.setFxPreampTenths(sb.getProgress() - 60);
            Runnable r = svcProxy[0];
            if(r != null) {
               r.run();
            }
         }
      });

      Runnable initialSync = uiSync[0];
      if(initialSync != null) {
         initialSync.run();
      }

      eqView.setListener(new Listener() {
         public void onEnd() {
            Runnable r = svcProxy[0];
            if(r != null) {
               r.run();
            }
         }
         public void onGain(int band, float gain) {
            currentGains[band] = gain;
            prefs.setFxCustomGains(AudioFx.encodeGains(currentGains));
            if(prefs.fxPreset() != 41) {
               prefs.setFxPreset(41);
            }
            curve.setGains(currentGains);
            AudioFx.Preset custom = AudioFx.PRESETS[41];
            presetName.setText(custom.name);
            presetSub.setText(custom.sub);
            for(int i = 0; i < rowBg.length; ++i) {
               boolean z = i == 41;
               if(z) {
                  GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{U.alpha(CYAN, 74), 441289983, 1052696});
                  gd.setCornerRadius(U.dp(context, 10.0F));
                  gd.setStroke(Math.max(1, U.dpi(context, 1.0F)), U.alpha(CYAN, 150));
                  rowBg[i].setBackground(gd);
                  rowName[i].setTextColor(-1);
                  rowSub[i].setTextColor(-4198401);
               } else {
                  rowBg[i].setBackground(U.roundBg(150994943, U.dp(context, 10.0F)));
                  rowName[i].setTextColor(-1445633);
                  rowSub[i].setTextColor(-7362860);
               }
               rowCheck[i].setVisibility(z ? 0 : 4);
            }
         }
      });

      resetBtn.setOnClickListener(new OnClickListener() {
         public void onClick(View v) {
            int preset = prefs.fxPreset();
            Runnable refresh = svcProxy[0];
            if(prefs.fxPreampTenths() != 0) {
               prefs.setFxPreampTenths(0);
               if(refresh != null) {
                  refresh.run();
               }
            }
            if(preset != 0) {
               prefs.setFxPreset(0);
               if(refresh != null) {
                  refresh.run();
               }
            }
            if(prefs.fxMaxOn() || prefs.fxReverbV3On() || prefs.fxCompOn()) {
               prefs.setFxMaxOn(false);
               prefs.setFxReverbV3On(false);
               prefs.setFxCompOn(false);
               prefs.setFxMaxLevel(68);
               prefs.setFxReverbV3Level(45);
               prefs.setFxCompThreshold(-18);
               prefs.setFxCompRatioTenths(40);
               if(refresh != null) {
                  refresh.run();
               }
            }
            if(stripSync[0] != null) {
               stripSync[0].run();
            }
            if(uiSync[0] != null) {
               uiSync[0].run();
            }
         }
      });

      selectorRef[0] = new PresetSelector() {
         public void select(int presetIdx, boolean applyAudio) {
            prefs.setFxPreset(presetIdx);
            if(presetIdx == 41) {
               float[] custom = AudioFx.customGains(prefs);
               System.arraycopy(custom, 0, currentGains, 0, Math.min(10, custom.length));
            } else {
               float[] gains = AudioFx.PRESETS[presetIdx].gains;
               System.arraycopy(gains, 0, currentGains, 0, Math.min(10, gains.length));
            }
            if(uiSync[0] != null) {
               uiSync[0].run();
            }
            if(applyAudio) {
               Runnable r = svcProxy[0];
               if(r != null) {
                  r.run();
               }
            }
         }
      };
      if(uiSync[0] != null) {
         uiSync[0].run();
      }
      host.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
   }

   private static void styleModuleBox(Context var0, LinearLayout var1, FxDialog.ModuleIconView var2, TextView var3, int var4, boolean var5) {
      if(var5) {
         GradientDrawable var6 = new GradientDrawable(Orientation.TL_BR, new int[]{U.alpha(var4, 54), 571480112});
         var6.setCornerRadius(U.dp(var0, 10.0F));
         var6.setStroke(Math.max(1, U.dpi(var0, 1.0F)), U.alpha(var4, 190));
         var1.setBackground(var6);
         var2.setTint(var4);
         var4 = -1;
      } else {
         var1.setBackground(U.roundBg(234881023, U.dp(var0, 10.0F), 587202559, 1.0F));
         var2.setTint(-7362860);
         var4 = -3418129;
      }

      var3.setTextColor(var4);
   }

   private static void styleToggle(TextView var0, boolean var1, int var2) {
      String var4;
      if(var1) {
         var4 = "● 已开启";
      } else {
         var4 = "○ 未开启";
      }

      var0.setText(var4);
      int var3;
      if(var1) {
         var3 = -16314337;
      } else {
         var3 = -4733466;
      }

      var0.setTextColor(var3);
      GradientDrawable var5;
      if(var1) {
         var5 = U.roundBg(var2, U.dp(var0.getContext(), 14.0F), U.alpha(-1, 90), 1.0F);
      } else {
         var5 = U.roundBg(587202559, U.dp(var0.getContext(), 14.0F), 1157627903, 1.0F);
      }

      var0.setBackground(var5);
   }

   private static void tintSeek(SeekBar var0, int var1) {
      try {
         var0.setProgressTintList(ColorStateList.valueOf(var1));
         var0.setThumbTintList(ColorStateList.valueOf(-1));
         var0.setProgressBackgroundTintList(ColorStateList.valueOf(872415231));
      } finally {
         return;
      }

   }

   private static TextView tv(Context var0, String var1, float var2, int var3, boolean var4) {
      TextView var5 = new TextView(var0);
      var5.setText(var1);
      var5.setTextColor(var3);
      var5.setTextSize(0, U.ts(var0, var2));
      var5.setTypeface(Typeface.DEFAULT, var4 ? Typeface.BOLD : Typeface.NORMAL);
      return var5;
   }

   private static void valShow(TextView var0, boolean var1, int var2, int var3) {
      String var5;
      if(!var1) {
         var5 = "关";
      } else {
         StringBuilder var6;
         if(var3 == 2) {
            var6 = new StringBuilder();
            var6.append(var2 - 30);
            var5 = "dB";
         } else {
            var6 = new StringBuilder();
            var6.append(var2);
            var5 = "%";
         }

         var6.append(var5);
         var5 = var6.toString();
      }

      var0.setText(var5);
      float var4;
      if(var1) {
         var4 = 1.0F;
      } else {
         var4 = 0.55F;
      }

      var0.setAlpha(var4);
   }

   static final class BrandIconView extends View {
      private final int idx;
      private final Paint p = new Paint(1);
      private final Path path = new Path();
      private final RectF r = new RectF();

      BrandIconView(Context var1, int var2) {
         super(var1);
         this.idx = var2;
      }

      protected void onDraw(Canvas var1) {
         int var14 = this.getWidth();
         int var13 = this.getHeight();
         if(var14 > 0 && var13 > 0) {
            int var11 = this.idx;
            String var18;
            if(var11 >= 0 && var11 < AudioFx.count()) {
               var18 = AudioFx.PRESETS[this.idx].name;
            } else {
               var18 = "";
            }

            boolean var15 = var18.startsWith("Apple");
            String var17 = null;
            byte var12 = 0;
            String var16;
            if(var15) {
               var11 = -14935010;
               var16 = null;
               var17 = "apple";
            } else if(var18.startsWith("Beats")) {
               var11 = -15263974;
               var16 = null;
               var17 = "beats";
            } else {
               label146: {
                  if(var18.startsWith("Bose")) {
                     var16 = "BOSE";
                  } else {
                     if(var18.startsWith("Sony")) {
                        var11 = -15000803;
                        var16 = "SONY";
                        break label146;
                     }

                     if(var18.startsWith("Samsung")) {
                        var11 = -15456096;
                        var16 = "S";
                        break label146;
                     }

                     if(var18.startsWith("Google")) {
                        var11 = -855310;
                        var16 = "G";
                        break label146;
                     }

                     if(var18.startsWith("AKG")) {
                        var16 = "AKG";
                        var11 = -15329770;
                        break label146;
                     }

                     if(var18.startsWith("HZSOUND")) {
                        var11 = -15966232;
                        var16 = "HZ";
                        break label146;
                     }

                     if(var18.startsWith("Moondrop")) {
                        var11 = -16087809;
                        var16 = null;
                        var17 = "moondrop";
                        break label146;
                     }

                     if(var18.startsWith("NiceHCK")) {
                        var11 = -14539218;
                        var16 = "N";
                        break label146;
                     }

                     if(var18.startsWith("OnePlus")) {
                        var11 = -1376216;
                        var16 = null;
                        var17 = "oneplus";
                        break label146;
                     }

                     if(var18.startsWith("OPPO")) {
                        var16 = "OPPO";
                        var11 = -15500741;
                        break label146;
                     }

                     if(var18.startsWith("QCY")) {
                        var16 = "QCY";
                        var11 = -16034120;
                        break label146;
                     }

                     if(!var18.startsWith("Sennheiser")) {
                        if(var18.startsWith("Simgot")) {
                           var11 = -13749184;
                           var16 = "Si";
                        } else if(var18.startsWith("TFZ")) {
                           var16 = "TFZ";
                           var11 = -14737629;
                        } else if(var18.startsWith("VSonic")) {
                           var11 = -14408148;
                           var16 = "V";
                        } else if(var18.startsWith("Whizzer")) {
                           var11 = -13881546;
                           var16 = "W";
                        } else {
                           var16 = null;
                           var11 = 0;
                        }
                        break label146;
                     }

                     var16 = "S";
                  }

                  var11 = -15658735;
               }
            }

            float var2;
            float var3;
            float var4;
            float var5;
            float var6;
            RectF var27;
            if(var11 == 0 && var17 == null) {
               var2 = (float)var14;
               var3 = var2 / 7.0F;

               for(var11 = var12; var11 < 5; ++var11) {
                  var4 = (float)var13;
                  int var22 = this.idx;
                  var5 = (new float[]{0.45F, 0.78F, 0.58F, 0.92F, 0.66F})[(var22 + var11) % 5];
                  var6 = 0.1F * var2 + (float)var11 * var3 * 1.35F;
                  Paint var29 = this.p;
                  if(var11 == 2) {
                     var22 = -10823425;
                  } else {
                     var22 = U.alpha(-11694849, 190);
                  }

                  var29.setColor(var22);
                  this.p.setStyle(Style.FILL);
                  var27 = new RectF(var6, var4 - var5 * var4, 0.75F * var3 + var6, var4);
                  var4 = 0.35F * var3;
                  var1.drawRoundRect(var27, var4, var4, this.p);
               }

               return;
            }

            Paint var20 = this.p;
            Style var19 = Style.FILL;
            var20.setStyle(var19);
            this.p.setColor(var11);
            var3 = (float)var14;
            var2 = var3 * 0.26F;
            RectF var25 = this.r;
            var4 = (float)var13;
            var25.set(0.0F, 0.0F, var3, var4);
            var1.drawRoundRect(this.r, var2, var2, this.p);
            var15 = "apple".equals(var17);
            byte var21 = -1;
            float var7;
            float var8;
            Path var26;
            if(var15) {
               var2 = var3 / 2.0F;
               var5 = var4 / 2.0F;
               this.p.setColor(-1);
               this.path.reset();
               var26 = this.path;
               var6 = var3 * 0.02F + var2;
               var7 = var5 - 0.12F * var4;
               var26.moveTo(var6, var7);
               this.path.quadTo(0.16F * var3 + var2, var5 - 0.38F * var4, 0.34F * var3 + var2, var5 - 0.26F * var4);
               this.path.quadTo(0.18F * var3 + var2, var5 - 0.05F * var4, var6, var7);
               var1.drawPath(this.path, this.p);
               var6 = 0.13F * var3;
               var7 = 0.02F * var4 + var5;
               var8 = 0.19F * var3;
               var1.drawCircle(var2 - var6, var7, var8, this.p);
               var1.drawCircle(var6 + var2, var7, var8, this.p);
               var27 = this.r;
               var6 = 0.29F * var3;
               var27.set(var2 - var6, var5 - 0.06F * var4, var6 + var2, 0.34F * var4 + var5);
               var1.drawOval(this.r, this.p);
               this.p.setColor(var11);
               var1.drawCircle(var2 + 0.31F * var3, var5 + var4 * 0.03F, var3 * 0.105F, this.p);
            } else {
               FontMetrics var28;
               if("beats".equals(var17)) {
                  this.p.setColor(-1);
                  this.p.setStyle(Style.STROKE);
                  this.p.setStrokeWidth(0.08F * var3);
                  var2 = var3 / 2.0F;
                  var4 /= 2.0F;
                  var1.drawCircle(var2, var4, 0.31F * var3, this.p);
                  this.p.setStyle(var19);
                  this.p.setTextAlign(Align.CENTER);
                  this.p.setTypeface(Typeface.DEFAULT_BOLD);
                  this.p.setTextSize(var3 * 0.54F);
                  var28 = this.p.getFontMetrics();
                  var1.drawText("b", var2, var4 - (var28.ascent + var28.descent) / 2.0F, this.p);
               } else if("oneplus".equals(var17)) {
                  this.p.setColor(-1);
                  this.p.setTextAlign(Align.CENTER);
                  this.p.setTypeface(Typeface.DEFAULT_BOLD);
                  this.p.setTextSize(0.42F * var3);
                  var28 = this.p.getFontMetrics();
                  var1.drawText("1+", var3 / 2.0F, var4 / 2.0F - (var28.ascent + var28.descent) / 2.0F, this.p);
               } else {
                  var15 = "moondrop".equals(var17);
                  var2 = 0.3F;
                  if(var15) {
                     this.p.setColor(-1);
                     var6 = var3 / 2.0F;
                     var8 = 0.54F * var4;
                     this.path.reset();
                     var26 = this.path;
                     var2 = var8 - 0.28F * var4;
                     var26.moveTo(var6, var2);
                     var26 = this.path;
                     float var9 = var3 * 0.3F;
                     var7 = var8 - 0.02F * var4;
                     var5 = 0.24F * var3;
                     float var10 = 0.3F * var4 + var8;
                     var26.cubicTo(var6 + var9, var7, var6 + var5, var10, var6, var10);
                     this.path.cubicTo(var6 - var5, var10, var6 - var9, var7, var6, var2);
                     var1.drawPath(this.path, this.p);
                     this.p.setColor(var11);
                     var1.drawCircle(var6, var8 + var4 * 0.07F, var3 * 0.085F, this.p);
                  } else if(var16 != null) {
                     Paint var23 = this.p;
                     var11 = var21;
                     if(var18.startsWith("Google")) {
                        var11 = -12417548;
                     }

                     var23.setColor(var11);
                     this.p.setTextAlign(Align.CENTER);
                     this.p.setTypeface(Typeface.DEFAULT_BOLD);
                     var11 = var16.length();
                     var23 = this.p;
                     if(var11 <= 1) {
                        var2 = 0.56F;
                     } else if(var11 == 2) {
                        var2 = 0.4F;
                     } else if(var11 != 3) {
                        var2 = 0.235F;
                     }

                     var23.setTextSize(var2 * var3);
                     FontMetrics var24 = this.p.getFontMetrics();
                     var1.drawText(var16, var3 / 2.0F, var4 / 2.0F - (var24.ascent + var24.descent) / 2.0F, this.p);
                  }
               }
            }
         }

      }
   }

   static final class CompressorMeterView extends View {
      private final Paint p = new Paint(1);
      private final Path pin = new Path();
      private final Path pout = new Path();
      private float ratio = 4.0F;
      private float thresholdDb = -18.0F;

      CompressorMeterView(Context var1) {
         super(var1);
         this.setLayerType(1, (Paint)null);
      }

      protected void onDraw(Canvas var1) {
         int var15 = this.getWidth();
         int var14 = this.getHeight();
         if(var15 > 0 && var14 > 0) {
            float var4 = U.dp(this.getContext(), 12.0F);
            float var2 = (float)var15;
            float var3 = (float)var14;
            RectF var16 = new RectF(0.0F, 0.0F, var2, var3);
            this.p.setStyle(Style.FILL);
            Paint var18 = this.p;
            TileMode var17 = TileMode.CLAMP;
            var18.setShader(new LinearGradient(0.0F, 0.0F, var2, var3, new int[]{-15986128, -15264703, -16115656}, (float[])null, var17));
            var1.drawRoundRect(var16, var4, var4, this.p);
            this.p.setShader((Shader)null);
            this.p.setStyle(Style.STROKE);
            this.p.setStrokeWidth(Math.max(1.0F, (float)U.dpi(this.getContext(), 1.0F)));
            this.p.setColor(587202559);

            for(var14 = 1; var14 < 4; ++var14) {
               var4 = (float)(var15 * var14) / 4.0F;
               var1.drawLine(var4, U.dp(this.getContext(), 8.0F), var4, var3 - U.dp(this.getContext(), 8.0F), this.p);
            }

            float var5 = U.dp(this.getContext(), 12.0F);
            var4 = var3 / 2.0F;
            var1.drawLine(var5, var4, var2 - U.dp(this.getContext(), 12.0F), var4, this.p);
            var5 = var3 * 0.38F;
            float var8 = (this.thresholdDb + 30.0F) / 30.0F;
            var3 = var4 - var8 * var5;
            this.p.setColor(-1711306150);
            this.p.setStrokeWidth(Math.max(1.2F, (float)U.dpi(this.getContext(), 1.0F)));
            var1.drawLine(U.dp(this.getContext(), 12.0F), var3, var2 - U.dp(this.getContext(), 12.0F), var3, this.p);
            float var9 = (float)SystemClock.uptimeMillis();
            this.p.setStrokeWidth(Math.max(2.0F, U.dp(this.getContext(), 2.0F)));
            this.pin.reset();
            this.pout.reset();
            float var6 = U.dp(this.getContext(), 14.0F);
            float var7 = var2 - U.dp(this.getContext(), 14.0F);
            var14 = 0;

            for(var3 = var4; var14 <= 90; ++var14) {
               var2 = (float)var14;
               float var10 = (var7 - var6) * var2 / (float)90 + var6;
               var2 = var2 * 0.14F + var9 * 0.0022F;
               var4 = (float)(Math.sin((double)var2) * 0.7799999713897705D + Math.sin((double)(var2 * 2.37F)) * 0.20000000298023224D);
               float var11 = var3 - var4 * var5;
               float var12 = 1.0F - var8;
               if(var4 > var12) {
                  var2 = (var4 - var12) / this.ratio + var12;
               } else {
                  float var13 = -var12;
                  var2 = var4;
                  if(var4 < var13) {
                     var2 = (var4 + var12) / this.ratio + var13;
                  }
               }

               var2 = var3 - var2 * var5;
               Path var19 = this.pin;
               if(var14 == 0) {
                  var19.moveTo(var10, var11);
                  this.pout.moveTo(var10, var2);
               } else {
                  var19.lineTo(var10, var11);
                  this.pout.lineTo(var10, var2);
               }
            }

            this.p.setColor(-1711296390);
            this.p.setAlpha(170);
            var1.drawPath(this.pin, this.p);
            this.p.setAlpha(255);
            this.p.setColor(-5076737);
            this.p.setStrokeWidth(Math.max(2.4F, U.dp(this.getContext(), 2.4F)));
            var1.drawPath(this.pout, this.p);
            this.p.setStyle(Style.FILL);
            this.p.setTextSize(U.ts(this.getContext(), 9.5F));
            this.p.setTypeface(Typeface.DEFAULT_BOLD);
            this.p.setColor(-11649);
            var4 = U.dp(this.getContext(), 6.0F);
            var2 = var3 - 0.72F * var5;
            var1.drawText("IN", var4 + var6, var2, this.p);
            this.p.setColor(-5076737);
            var1.drawText("OUT", var7 - U.dp(this.getContext(), 34.0F), var3 + var5 * 0.86F, this.p);
            this.p.setTextSize(U.ts(this.getContext(), 8.5F));
            this.p.setColor(-5653536);
            StringBuilder var20 = new StringBuilder();
            var20.append("THR ");
            var20.append((int)this.thresholdDb);
            var20.append(" dB  ·  ");
            var20.append(FxDialog.fmtRatio(this.ratio));
            var1.drawText(var20.toString(), var6 + U.dp(this.getContext(), 42.0F), var2, this.p);
            this.postInvalidateOnAnimation();
         }

      }

      void setValues(int var1, float var2) {
         this.thresholdDb = (float)var1;
         this.ratio = Math.max(1.0F, var2);
         this.invalidate();
      }
   }

   static final class CurveView extends View {
      private final Path curvePath = new Path();
      private final Path fillPath = new Path();
      private final float[] gains = new float[10];
      private final Paint p = new Paint(1);
      private final float[] px = new float[10];
      private final float[] py = new float[10];
      private final long t0 = SystemClock.uptimeMillis();

      CurveView(Context var1) {
         super(var1);
         this.setLayerType(1, (Paint)null);
      }

      protected void onDraw(Canvas var1) {
         int var11 = this.getWidth();
         int var12 = this.getHeight();
         if(var11 > 0 && var12 > 0) {
            Context var16 = this.getContext();
            float var2 = U.dp(var16, 14.0F);
            float var5 = (float)var11;
            float var4 = (float)var12;
            RectF var17 = new RectF(0.0F, 0.0F, var5, var4);
            Paint var18 = new Paint(1);
            TileMode var19 = TileMode.CLAMP;
            var18.setShader(new LinearGradient(0.0F, 0.0F, var5, var4, new int[]{-16379858, -16049587, -14413747}, (float[])null, var19));
            var1.drawRoundRect(var17, var2, var2, var18);
            var11 = var1.save();
            Path var23 = new Path();
            var23.addRoundRect(var17, var2, var2, Direction.CW);
            var1.clipPath(var23);
            long var14 = SystemClock.uptimeMillis() - this.t0;
            float var7 = var5 / 38.0F;
            float var6 = var4 / 17.0F;
            this.p.setStyle(Style.FILL);

            float var3;
            float var8;
            float var9;
            float var10;
            for(var2 = var7 * 0.5F; var2 < var5; var2 += var7) {
               for(var3 = var6 * 0.5F; var3 < var4; var3 += var6) {
                  var9 = var2 / var5;
                  var10 = var3 / var4;
                  var8 = (float)var14;
                  var12 = (int)((var9 * 0.55F + var10 * 0.45F) * 30.0F);
                  this.p.setColor(Color.HSVToColor(Math.max(10, Math.min(70, var12 + 26)), new float[]{(190.0F * var9 + 80.0F * var10 + var8 * 0.012F) % 360.0F, 0.78F, 1.0F}));
                  var1.drawCircle(var2, var3, Math.max(1.1F, U.dp(var16, 0.65F)), this.p);
               }
            }

            this.p.setStyle(Style.STROKE);
            this.p.setStrokeWidth(Math.max(1.0F, U.dp(var16, 0.5F)));
            this.p.setColor(536870911);
            var9 = U.dp(var16, 9.0F);
            var8 = U.dp(var16, 9.0F);
            var7 = U.dp(var16, 15.0F);
            var6 = var4 - U.dp(var16, 18.0F);
            var12 = 1;
            var2 = var5;

            for(var3 = var4; var12 <= 3; ++var12) {
               var4 = var7 + (var6 - var7) * (float)var12 / 4.0F;
               var1.drawLine(var9, var4, var2 - var8, var4, this.p);
            }

            var4 = (var7 + var6) / 2.0F;
            var5 = (var6 - var7) / 2.0F;

            for(var12 = 0; var12 < 10; ++var12) {
               this.px[var12] = (var2 - var9 - var8) * (float)var12 / 9.0F + var9;
               var10 = Math.max(-12.0F, Math.min(12.0F, this.gains[var12]));
               this.py[var12] = var4 - var10 / 12.0F * var5 * 0.86F;
               var10 = this.px[var12];
               var1.drawLine(var10, var7, var10, var6, this.p);
            }

            this.curvePath.reset();
            this.curvePath.moveTo(this.px[0], this.py[0]);

            int var13;
            for(var12 = 0; var12 < 9; var12 = var13) {
               float[] var21 = this.px;
               var5 = var21[var12];
               var13 = var12 + 1;
               var4 = var21[var13];
               var5 = (var5 + var4) / 2.0F;
               var23 = this.curvePath;
               var21 = this.py;
               var8 = var21[var12];
               var9 = var21[var13];
               var23.cubicTo(var5, var8, var5, var9, var4, var9);
            }

            this.fillPath.reset();
            this.fillPath.set(this.curvePath);
            this.fillPath.lineTo(this.px[9], var6);
            this.fillPath.lineTo(this.px[0], var6);
            this.fillPath.close();
            var18 = new Paint(1);
            var18.setStyle(Style.FILL);
            TileMode var22 = TileMode.CLAMP;
            var18.setShader(new LinearGradient(0.0F, var7, 0.0F, var6, new int[]{2002442495, 860720383, 2365002}, new float[]{0.0F, 0.55F, 1.0F}, var22));
            var1.drawPath(this.fillPath, var18);
            Paint var25 = this.p;
            Style var26 = Style.STROKE;
            var25.setStyle(var26);
            Paint var20 = this.p;
            Cap var27 = Cap.ROUND;
            var20.setStrokeCap(var27);
            this.p.setStrokeJoin(Join.ROUND);
            this.p.setShader((Shader)null);
            this.p.setColor(1079695615);
            this.p.setStrokeWidth(U.dp(var16, 8.0F));
            var1.drawPath(this.curvePath, this.p);
            this.p.setColor(810388735);
            this.p.setStrokeWidth(U.dp(var16, 5.0F));
            var1.drawPath(this.curvePath, this.p);
            var20 = new Paint(1);
            var20.setStyle(var26);
            var20.setStrokeCap(var27);
            var20.setStrokeWidth(Math.max(1.6F, U.dp(var16, 2.1F)));
            var20.setShader(new LinearGradient(0.0F, 0.0F, var2, 0.0F, new int[]{-10823425, -11694849, -7706369, -41008}, (float[])null, var22));
            var1.drawPath(this.curvePath, var20);

            for(var12 = 0; var12 < 10; ++var12) {
               Paint var24 = new Paint(1);
               var24.setStyle(Style.FILL);
               var24.setColor(-1);
               var1.drawCircle(this.px[var12], this.py[var12], U.dp(var16, 2.2F), var24);
               var24.setStyle(Style.STROKE);
               var24.setStrokeWidth(U.dp(var16, 1.1F));
               var24.setColor(U.alpha(-10823425, 200));
               var1.drawCircle(this.px[var12], this.py[var12], U.dp(var16, 4.2F), var24);
            }

            this.p.setStyle(Style.FILL);
            this.p.setTextAlign(Align.CENTER);
            this.p.setTextSize(U.ts(var16, 8.0F));
            this.p.setTypeface(Typeface.DEFAULT);
            this.p.setColor(-1714428673);

            for(var12 = 0; var12 < 10; ++var12) {
               var1.drawText(AudioFx.FREQ_LABELS[var12], this.px[var12], var3 - U.dp(var16, 4.5F), this.p);
            }

            var1.restoreToCount(var11);
            if(this.isAttachedToWindow()) {
               this.postInvalidateDelayed(70L);
            }
         }

      }

      void setGains(float[] var1) {
         for(int var3 = 0; var3 < 10; ++var3) {
            float[] var4 = this.gains;
            float var2;
            if(var1 != null && var3 < var1.length) {
               var2 = var1[var3];
            } else {
               var2 = 0.0F;
            }

            var4[var3] = var2;
         }

         this.invalidate();
      }
   }

   static final class EqView extends View {
      private final float[] gains = new float[10];
      private FxDialog.Listener listener;
      private final Paint p = new Paint(1);

      EqView(Context var1) {
         super(var1);
         this.setLayerType(1, (Paint)null);
      }

      private void applyTouch(float var1, float var2, int var3, float var4, float var5) {
         int var9 = 0;
         int var10 = 0;

         float var6;
         for(float var7 = Float.MAX_VALUE; var9 < 10; var7 = var6) {
            float var8 = Math.abs(var1 - this.bandX(var9, (float)var3));
            var6 = var7;
            if(var8 < var7) {
               var10 = var9;
               var6 = var8;
            }

            ++var9;
         }

         var1 = Math.max(-12.0F, Math.min(12.0F, (float)Math.round((var4 - var2) / var5 * 12.0F * 2.0F) / 2.0F));
         this.gains[var10] = var1;
         this.invalidate();
         FxDialog.Listener var11 = this.listener;
         if(var11 != null) {
            var11.onGain(var10, var1);
         }

      }

      private float bandX(int var1, float var2) {
         float var4 = this.padL();
         float var3 = this.padR();
         return var2 <= var4 + var3?var2 / 2.0F:var4 + (var2 - var4 - var3) * (float)var1 / 9.0F;
      }

      private float bottom() {
         return (float)this.getHeight() - U.dp(this.getContext(), 20.0F);
      }

      private float padL() {
         return U.dp(this.getContext(), 10.0F);
      }

      private float padR() {
         return U.dp(this.getContext(), 10.0F);
      }

      private float top() {
         return U.dp(this.getContext(), 16.0F);
      }

      protected void onDraw(Canvas var1) {
         int var11 = this.getWidth();
         int var14 = this.getHeight();
         if(var11 > 0 && var14 > 0) {
            Context var17 = this.getContext();
            float var2 = this.padL();
            float var5 = this.padR();
            float var6 = this.top();
            float var7 = this.bottom();
            float var4 = (var6 + var7) / 2.0F;
            float var8 = (var7 - var6) / 2.0F;
            Paint var15 = new Paint(1);
            Style var19 = Style.STROKE;
            var15.setStyle(var19);
            Cap var18 = Cap.ROUND;
            var15.setStrokeCap(var18);
            var15.setStrokeWidth(U.dp(var17, 2.0F));
            var15.setColor(687865855);
            Paint var16 = new Paint(1);
            var16.setStyle(var19);
            var16.setStrokeCap(var18);
            var16.setStrokeWidth(U.dp(var17, 3.2F));

            for(int var12 = 0; var12 < 10; ++var12) {
               float var3;
               if(var11 <= (int)(var2 + var5)) {
                  var3 = (float)var11 / 2.0F;
               } else {
                  var3 = ((float)var11 - var2 - var5) * (float)var12 / 9.0F + var2;
               }

               float var9 = Math.max(-12.0F, Math.min(12.0F, this.gains[var12]));
               float var10 = var4 - var9 / 12.0F * var8 * 0.92F;
               var1.drawLine(var3, var6, var3, var7, var15);
               int var13;
               if(var9 >= 0.0F) {
                  var13 = -10823425;
               } else {
                  var13 = -25237;
               }

               var16.setColor(var13);
               var1.drawLine(var3, var4, var3, var10, var16);
               Paint var21 = new Paint(1);
               Style var20 = Style.FILL;
               var21.setStyle(var20);
               var21.setColor(-16117200);
               var1.drawCircle(var3, var10, U.dp(var17, 5.8F), var21);
               var21.setStyle(Style.STROKE);
               var21.setStrokeWidth(U.dp(var17, 1.8F));
               if(var9 >= 0.0F) {
                  var13 = -10823425;
               } else {
                  var13 = -25237;
               }

               var21.setColor(var13);
               var1.drawCircle(var3, var10, U.dp(var17, 5.2F), var21);
               var21.setStyle(var20);
               var21.setColor(-1);
               var1.drawCircle(var3, var10, U.dp(var17, 1.5F), var21);
               this.p.setStyle(var20);
               this.p.setTextAlign(Align.CENTER);
               this.p.setTextSize(U.ts(var17, 7.8F));
               this.p.setColor(-1279272705);
               var1.drawText(AudioFx.FREQ_LABELS[var12], var3, (float)var14 - U.dp(var17, 5.0F), this.p);
            }
         }

      }

      public boolean onTouchEvent(MotionEvent var1) {
         int var5 = this.getWidth();
         int var6 = this.getHeight();
         if(var5 > 0 && var6 > 0) {
            float var4 = this.top();
            float var3 = this.bottom();
            float var2 = (var4 + var3) / 2.0F;
            var3 = Math.max(1.0F, (var3 - var4) / 2.0F);
            var6 = var1.getActionMasked();
            if(var6 != 0) {
               label41: {
                  if(var6 != 1) {
                     if(var6 == 2) {
                        break label41;
                     }

                     if(var6 != 3) {
                        return super.onTouchEvent(var1);
                     }
                  }

                  if(this.getParent() != null) {
                     this.getParent().requestDisallowInterceptTouchEvent(false);
                  }

                  if(var1.getActionMasked() == 1) {
                     FxDialog.Listener var7 = this.listener;
                     if(var7 != null) {
                        var7.onEnd();
                     }
                  }

                  return true;
               }
            } else if(this.getParent() != null) {
               this.getParent().requestDisallowInterceptTouchEvent(true);
            }

            this.applyTouch(var1.getX(), var1.getY(), var5, var2, var3);
            return true;
         } else {
            return false;
         }
      }

      void setGains(float[] var1) {
         int var3 = 0;

         while(true) {
            float[] var4 = this.gains;
            if(var3 >= var4.length) {
               this.invalidate();
               return;
            }

            float var2;
            if(var1 != null && var3 < var1.length) {
               var2 = var1[var3];
            } else {
               var2 = 0.0F;
            }

            var4[var3] = var2;
            ++var3;
         }
      }

      void setListener(FxDialog.Listener var1) {
         this.listener = var1;
      }
   }

   interface Listener {
      void onEnd();

      void onGain(int var1, float var2);
   }

   static final class MiniBarsView extends View {
      private final int idx;
      private final Paint p = new Paint(1);

      MiniBarsView(Context var1, int var2) {
         super(var1);
         this.idx = var2;
      }

      protected void onDraw(Canvas var1) {
         int var7 = this.getWidth();
         int var9 = this.getHeight();
         float var3 = (float)var7;
         float var2 = var3 / 7.0F;

         for(var7 = 0; var7 < 5; ++var7) {
            float var4 = (float)var9;
            int var8 = this.idx;
            float var6 = (new float[]{0.45F, 0.78F, 0.58F, 0.92F, 0.66F})[(var8 + var7) % 5];
            float var5 = 0.1F * var3 + (float)var7 * var2 * 1.35F;
            Paint var10 = this.p;
            if(var7 == 2) {
               var8 = -10823425;
            } else {
               var8 = U.alpha(-11694849, 190);
            }

            var10.setColor(var8);
            this.p.setStyle(Style.FILL);
            RectF var11 = new RectF(var5, var4 - var6 * var4, 0.75F * var2 + var5, var4);
            var4 = 0.35F * var2;
            var1.drawRoundRect(var11, var4, var4, this.p);
         }

      }
   }

   static final class ModuleIconView extends View {
      private int color;
      private final Paint p;
      private final int type;

      ModuleIconView(Context var1, int var2) {
         super(var1);
         Paint var3 = new Paint(1);
         this.p = var3;
         this.color = -10823425;
         this.type = var2;
         var3.setStrokeCap(Cap.ROUND);
         var3.setStyle(Style.STROKE);
      }

      protected void onDraw(Canvas var1) {
         float var3 = (float)this.getWidth();
         float var4 = (float)this.getHeight();
         if(var3 > 0.0F && var4 > 0.0F) {
            float var5 = var3 / 2.0F;
            float var2 = var4 / 2.0F;
            var4 = Math.min(var3, var4);
            this.p.setColor(this.color);
            Paint var11 = this.p;
            Style var12 = Style.STROKE;
            var11.setStyle(var12);
            this.p.setStrokeWidth(Math.max(1.5F, 0.065F * var4));
            int var9 = this.type;
            if(var9 == 0) {
               this.p.setAlpha(90);
               var1.drawCircle(var5, var2, 0.44F * var4, this.p);
               this.p.setAlpha(150);
               var1.drawCircle(var5, var2, 0.31F * var4, this.p);
               this.p.setAlpha(255);
               var1.drawCircle(var5, var2, 0.17F * var4, this.p);
               this.p.setStyle(Style.FILL);
               var1.drawCircle(var5, var2, 0.075F * var4, this.p);
               this.p.setStyle(var12);
               this.p.setStrokeWidth(Math.max(1.2F, 0.05F * var4));

               for(var9 = 0; var9 < 2; ++var9) {
                  var3 = ((float)var9 * 0.1F + 0.4F) * var4;
                  RectF var16 = new RectF(var5 - var3, var2 - var3, var5 + var3, var3 + var2);
                  Paint var15 = this.p;
                  short var13;
                  if(var9 == 0) {
                     var13 = 220;
                  } else {
                     var13 = 120;
                  }

                  var15.setAlpha(var13);
                  var1.drawArc(var16, -55.0F, 110.0F, false, this.p);
                  var1.drawArc(var16, 125.0F, 110.0F, false, this.p);
               }
            } else {
               float var6;
               float var7;
               if(var9 == 1) {
                  this.p.setStyle(Style.FILL);
                  var5 = var3 * 0.24F;
                  var1.drawCircle(var5, var2, 0.075F * var4, this.p);
                  this.p.setStyle(var12);

                  for(var9 = 0; var9 < 4; ++var9) {
                     var6 = (float)var9;
                     var7 = (var6 * 0.1F + 0.14F) * var4;
                     this.p.setAlpha(255 - var9 * 48);
                     this.p.setStrokeWidth(Math.max(1.5F, (0.06F - var6 * 0.008F) * var4));
                     var1.drawArc(new RectF(var5 - var7, var2 - var7, var5 + var7, var7 + var2), -48.0F, 96.0F, false, this.p);
                  }

                  this.p.setAlpha(150);
                  this.p.setStrokeWidth(Math.max(1.2F, 0.04F * var4));
                  var6 = var4 * 0.34F;
                  var4 = var2 + var6;
                  var3 *= 0.78F;
                  var1.drawLine(var5, var4, var3, var4, this.p);
                  var2 -= var6;
                  var1.drawLine(var5, var2, var3, var2, this.p);
               } else if(var9 == 2) {
                  this.p.setAlpha(160);
                  this.p.setStrokeWidth(Math.max(1.2F, 0.045F * var4));
                  var5 = var3 * 0.14F;
                  float var8 = var4 * 0.3F;
                  var7 = var2 - var8;
                  var6 = var3 * 0.86F;
                  var1.drawLine(var5, var7, var6, var7, this.p);
                  var7 = var2 + var8;
                  var1.drawLine(var5, var7, var6, var7, this.p);
                  this.p.setAlpha(255);
                  var11 = this.p;
                  var5 = 0.07F * var4;
                  var11.setStrokeWidth(Math.max(1.8F, var5));
                  Path var14 = new Path();

                  for(var9 = 0; var9 <= 20; ++var9) {
                     var7 = (float)var9;
                     var6 = (0.022F * var7 + 0.16F) * var3;
                     var7 = (float)Math.sin((double)(var7 * 0.85F)) * var4 * 0.27F + var2;
                     if(var9 == 0) {
                        var14.moveTo(var6, var7);
                     } else {
                        var14.lineTo(var6, var7);
                     }
                  }

                  var1.drawPath(var14, this.p);
                  this.p.setColor(-4609793);
                  this.p.setStrokeWidth(Math.max(1.5F, 0.055F * var4));
                  var14 = new Path();

                  for(var9 = 0; var9 <= 20; ++var9) {
                     var7 = (float)var9;
                     var6 = (0.018F * var7 + 0.5F) * var3;
                     var7 = (float)Math.sin((double)(var7 * 0.85F)) * var4 * 0.14F + var2;
                     if(var9 == 0) {
                        var14.moveTo(var6, var7);
                     } else {
                        var14.lineTo(var6, var7);
                     }
                  }

                  var1.drawPath(var14, this.p);
                  this.p.setStyle(Style.FILL);
                  var14 = new Path();
                  var14.moveTo(0.48F * var3, var2);
                  var3 *= 0.43F;
                  var14.lineTo(var3, var2 - var5);
                  var14.lineTo(var3, var2 + var5);
                  var14.close();
                  var1.drawPath(var14, this.p);
               } else {
                  this.p.setStrokeWidth(Math.max(2.0F, 0.075F * var4));

                  for(var9 = 0; var9 < 5; ++var9) {
                     var6 = var3 * ((float)var9 * 0.16F + 0.18F);
                     var11 = this.p;
                     int var10;
                     if(var9 == 3) {
                        var10 = 255;
                     } else {
                        var10 = var9 * 16 + 155;
                     }

                     var11.setAlpha(var10);
                     this.p.setStyle(Style.STROKE);
                     var5 = var2 + var4 * 0.34F;
                     var1.drawLine(var6, var5, var6, var5 - (new float[]{0.28F, 0.58F, 0.42F, 0.76F, 0.5F})[var9] * var4 * 0.68F, this.p);
                  }

                  this.p.setStyle(Style.FILL);
                  this.p.setAlpha(220);
                  var1.drawCircle(var3 * 0.82F, var2 - 0.22F * var4, var4 * 0.06F, this.p);
               }
            }

            this.p.setAlpha(255);
         }

      }

      void setTint(int var1) {
         this.color = var1;
         this.invalidate();
      }
   }

   private interface PresetSelector {
      void select(int var1, boolean var2);
   }
}
