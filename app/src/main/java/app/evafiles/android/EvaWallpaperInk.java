package app.evafiles.android;

import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.util.Random;

/** Book and workshop motifs from ShadowDesk; drawn only into the viewport cache. */
final class EvaWallpaperInk {
    final int mode;
    final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path path=new Path();
    final float[] xs=new float[320],ys=new float[320],sizes=new float[320],angles=new float[320];
    final int[] motifs=new int[320],tones=new int[320];
    int count;
    EvaWallpaperInk(int mode) {
        this.mode=mode;
        ink.setStyle(Paint.Style.STROKE); ink.setStrokeCap(Paint.Cap.ROUND); ink.setStrokeJoin(Paint.Join.ROUND);
    }
    void layout(float w,float h) {
        count=0;
        if (mode==2) return;
        if (mode==0) {
            for(int row=0;28+83*row<h+24 && count<xs.length;row++) {
                for(int col=0;26-(row&1)*38+80*col<w+24 && count<xs.length;col++) {
                    int glyph=(row*3+col*5)%6;
                    xs[count]=26-(row&1)*38+80*col; ys[count]=28+83*row;
                    motifs[count]=glyph; angles[count]=(glyph-2)*9; sizes[count]=1f; tones[count++]=9;
                }
            }
            return;
        }
        Random r=new Random(7012301L+mode*9283);
        int target=Math.min(xs.length,Math.max(3,(int)((w+24)*(h+24)/3900f)));
        for(int trial=0;trial<target*38 && count<target;trial++) {
            float x=r.nextFloat()*(w+18)-9,y=r.nextFloat()*(h+18)-9,scale=.56f+r.nextFloat()*.78f;
            boolean free=true;
            for(int j=0;j<count;j++){
                float dx=x-xs[j],dy=y-ys[j],gap=27+8*(scale+sizes[j]);
                if(dx*dx+dy*dy<gap*gap){free=false;break;}
            }
            if(!free)continue;
            xs[count]=x;ys[count]=y;sizes[count]=scale;angles[count]=r.nextFloat()*88-44;
            motifs[count]=r.nextInt(6);tones[count++]=r.nextInt(18);
        }
    }
    void draw(Canvas c,int neutral,boolean light,boolean soft) {
        int[] colors=light?new int[]{0xff69428e,0xff20736c,0xff995117,0xff9b3c63,0xff345c93}
                          :new int[]{0xffc59fff,0xff83d3ba,0xffffb56e,0xfff1a1ba,0xff90c9ff};
        ink.setStrokeWidth(soft?2.5f:1.15f);
        ink.setMaskFilter(soft?new BlurMaskFilter(4.6f,BlurMaskFilter.Blur.NORMAL):null);
        for (int i=0;i<count;i++){
            int tone=tones[i];
            int tint=tone<5?colors[tone]:neutral;
            int alpha=soft?42:(tone<5?75:58);
            ink.setColor((tint&0xffffff)|(alpha<<24));
            int layer=c.save();c.translate(xs[i],ys[i]);c.rotate(angles[i]);c.scale(sizes[i],sizes[i]);
            stamp(c,motifs[i]);
            c.restoreToCount(layer);
        }
        ink.setMaskFilter(null);
    }
    private void stamp(Canvas c,int n) {
        if(n==5){glimmer(c,4);return;}
        switch(mode) {
            case 0: if(n==0)book(c);else if(n==1)page(c);else if(n==2)lamp(c);else star(c,n);break;
            case 1: if(n==0)moon(c);else if(n==1)mail(c);else if(n==2)paperPlane(c);else if(n==3)glimmer(c,9);else cloud(c);break;
            case 3: if(n==0)notebook(c);else if(n==1)pencil(c);else if(n==2)cup(c);else if(n==3)mail(c);else lamp(c);break;
            case 4: if(n==0)mountain(c);else if(n==1)trail(c);else if(n==2)pine(c);else if(n==3)compass(c);else cloud(c);break;
            case 5: if(n==0)wave(c);else if(n==1)shell(c);else if(n==2)boat(c);else if(n==3)fish(c);else cloud(c);break;
            case 6: if(n==0)planet(c);else if(n==1)orbit(c);else if(n==2)moon(c);else if(n==3)comet(c);else glimmer(c,10);break;
            case 7: if(n==0)gem(c);else if(n==1)crystal(c);else if(n==2)prism(c);else if(n==3)glimmer(c,10);else compass(c);break;
            case 8: if(n==0)leaf(c);else if(n==1)flower(c);else if(n==2)seed(c);else if(n==3)butterfly(c);else pine(c);break;
        }
    }
    void preview(Canvas c,float w,float h,int major,int minor) {
        if(mode==2||w<1||h<1)return;
        int saved=c.save();c.scale(w/60f,h/43f);
        ink.setMaskFilter(null);ink.setStrokeWidth(2.1f);ink.setColor(major);
        int a=c.save();c.translate(22,23);c.rotate(-12);c.scale(.86f,.86f);stamp(c,0);c.restoreToCount(a);
        ink.setColor(minor);
        a=c.save();c.translate(44,16);c.rotate(18);c.scale(.57f,.57f);stamp(c,mode==0?5:1);c.restoreToCount(a);
        c.restoreToCount(saved);
    }
    void book(Canvas c){c.drawRoundRect(-13,-8,13,9,2,2,ink);line(c,0,-7,0,9);line(c,-10,-2,-3,-2);line(c,3,2,9,2);}
    void page(Canvas c){c.drawRoundRect(-10,-12,9,12,2,2,ink);line(c,-6,-4,4,-4);line(c,-6,1,6,1);line(c,-6,6,3,6);}
    void star(Canvas c,int seed){float r=seed%3==0?8:5;line(c,-r,0,r,0);line(c,0,-r,0,r);if(seed%2==0){line(c,-3,-3,3,3);line(c,-3,3,3,-3);}dot(c,12,-7,1.1f);}
    void line(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,ink);}
    void dot(Canvas c,float x,float y,float r){c.drawCircle(x,y,r,ink);}
    void start(float x,float y){path.reset();path.moveTo(x,y);}
    void draw(Canvas c){c.drawPath(path,ink);}
    void glimmer(Canvas c,float k){start(0,-k);path.quadTo(1,-1,k*.61f,0);path.quadTo(1,1,0,k);path.quadTo(-1,1,-k*.61f,0);path.quadTo(-1,-1,0,-k);path.close();draw(c); if(k>7)dot(c,11,-6,1.2f);}
    void mail(Canvas c){c.drawRoundRect(-14,-9,14,9,3,3,ink);start(-13,-6);path.quadTo(-5,1,0,3);path.quadTo(7,0,13,-6);draw(c);}
    void notebook(Canvas c){c.drawRoundRect(-11,-15,11,15,2,2,ink);line(c,-6,-14,-6,14);line(c,-2,-7,7,-7);line(c,-2,-2,5,-2);line(c,-2,3,7,3);}
    void pencil(Canvas c){start(-12,10);path.lineTo(-10,3);path.lineTo(8,-14);path.lineTo(13,-9);path.lineTo(-5,9);path.lineTo(-12,10);draw(c);line(c,5,-11,10,-6);line(c,-10,3,-5,9);}
    void cup(Canvas c){start(-11,-5);path.lineTo(8,-5);path.lineTo(5,10);path.lineTo(-8,10);path.lineTo(-11,-5);draw(c);start(8,-4);path.cubicTo(19,-8,18,7,7,5);draw(c);c.drawArc(-4,-17,2,-7,90,180,false,ink);}
    void lamp(Canvas c){start(-10,1);path.lineTo(-6,-10);path.lineTo(6,-10);path.lineTo(10,1);path.lineTo(-10,1);draw(c);line(c,0,2,0,12);line(c,-7,12,7,12);}
    void moon(Canvas c){start(5,-12);path.cubicTo(-14,-15,-19,8,-4,12);path.cubicTo(3,14,10,10,12,5);path.cubicTo(0,9,-5,-6,5,-12);draw(c);dot(c,14,-7,1.1f);}
    void paperPlane(Canvas c){start(-15,-2);path.lineTo(15,-12);path.lineTo(8,13);path.lineTo(0,5);path.lineTo(-5,11);path.lineTo(-5,4);path.lineTo(-15,-2);draw(c);line(c,-5,4,15,-12);line(c,0,5,15,-12);}
    void cloud(Canvas c){start(-13,7);path.cubicTo(-22,1,-15,-6,-9,-5);path.cubicTo(-10,-15,4,-15,7,-7);path.cubicTo(18,-10,24,5,13,7);path.lineTo(-13,7);draw(c);}
    void mountain(Canvas c){start(-18,11);path.lineTo(-5,-11);path.lineTo(3,0);path.lineTo(9,-7);path.lineTo(20,11);path.lineTo(-18,11);draw(c);start(-10,-3);path.lineTo(-7,-1);path.lineTo(-5,-4);path.lineTo(-2,-1);draw(c);dot(c,14,-12,2);}
    void trail(Canvas c){start(-17,10);path.cubicTo(-8,-12,13,14,16,-13);draw(c);dot(c,-17,10,2.1f);dot(c,16,-13,2.1f);dot(c,0,-13,1.3f);}
    void pine(Canvas c){start(0,-15);path.lineTo(-8,-3);path.lineTo(-4,-3);path.lineTo(-11,6);path.lineTo(11,6);path.lineTo(4,-3);path.lineTo(8,-3);path.lineTo(0,-15);draw(c);line(c,0,7,0,13);}
    void compass(Canvas c){dot(c,0,0,12);start(5,-8);path.lineTo(2,3);path.lineTo(-6,8);path.lineTo(-2,-2);path.lineTo(5,-8);draw(c);line(c,0,-16,0,-13);}
    void wave(Canvas c){start(-17,6);path.cubicTo(-9,6,-7,-12,4,-9);path.cubicTo(12,-8,15,1,8,3);path.cubicTo(3,4,1,0,5,-3);draw(c); start(-12,12);path.quadTo(-3,7,4,10);path.quadTo(11,12,18,7);draw(c);}
    void shell(Canvas c){start(0,11);path.cubicTo(-6,7,-18,0,-13,-7);path.cubicTo(-9,-13,-4,-9,0,-12);path.cubicTo(5,-9,11,-13,15,-6);path.cubicTo(18,0,7,8,0,11);draw(c);line(c,0,9,-7,-6);line(c,0,9,0,-9);line(c,0,9,8,-5);}
    void boat(Canvas c){start(-15,5);path.lineTo(16,5);path.lineTo(10,12);path.lineTo(-9,12);path.lineTo(-15,5);draw(c);start(0,3);path.lineTo(0,-14);path.lineTo(12,2);path.lineTo(0,3);draw(c);line(c,-3,3,-3,-10);}
    void fish(Canvas c){start(9,0);path.cubicTo(0,-13,-16,-7,-16,0);path.cubicTo(-13,9,0,10,9,0);path.lineTo(15,-7);path.lineTo(15,7);path.lineTo(9,0);draw(c);dot(c,-10,-1,1);}
    void planet(Canvas c){dot(c,0,0,10);c.drawOval(-18,-4,18,4,ink);c.drawArc(-7,-7,7,7,205,55,false,ink);}
    void orbit(Canvas c){start(-14,7);path.lineTo(-7,-6);path.lineTo(1,-3);path.lineTo(7,7);path.lineTo(16,-9);draw(c);dot(c,-14,7,2);dot(c,-7,-6,2.2f);dot(c,1,-3,1.6f);dot(c,7,7,1.8f);dot(c,16,-9,2);}
    void comet(Canvas c){dot(c,8,2,7);line(c,-16,-12,2,-3);line(c,-17,-5,1,2);line(c,-12,2,2,6);}
    void gem(Canvas c){start(-16,-3);path.lineTo(-9,-10);path.lineTo(9,-10);path.lineTo(16,-3);path.lineTo(0,14);path.lineTo(-16,-3);path.lineTo(16,-3);draw(c);start(-9,-10);path.lineTo(-5,-3);path.lineTo(0,14);path.lineTo(5,-3);path.lineTo(9,-10);draw(c);}
    void crystal(Canvas c){start(-6,12);path.lineTo(-7,-5);path.lineTo(-1,-15);path.lineTo(6,-7);path.lineTo(7,12);path.lineTo(-6,12);draw(c);start(-7,-5);path.lineTo(0,-2);path.lineTo(6,-7);draw(c);line(c,0,-2,1,12);}
    void prism(Canvas c){start(-13,10);path.lineTo(0,-12);path.lineTo(13,10);path.lineTo(-13,10);draw(c);line(c,-5,4,15,-1);line(c,-2,6,16,4);}
    void flower(Canvas c){for(int i=0;i<5;i++){double a=i*2*Math.PI/5;dot(c,(float)Math.cos(a)*7,(float)Math.sin(a)*7,4.1f);}dot(c,0,0,2.5f);line(c,0,11,-2,17);}
    void leaf(Canvas c){start(-13,10);path.cubicTo(-16,-5,2,-15,14,-11);path.cubicTo(13,2,-1,17,-13,10);draw(c);line(c,-13,10,8,-7);line(c,-5,4,-6,-4);line(c,1,0,8,1);}
    void seed(Canvas c){start(0,13);path.cubicTo(1,3,2,-4,-3,-9);draw(c);start(0,4);path.cubicTo(-12,5,-16,-5,-13,-9);path.cubicTo(-8,-9,-3,-5,0,4);draw(c);start(1,2);path.cubicTo(1,-6,10,-13,14,-10);path.cubicTo(15,-3,8,1,1,2);draw(c);}
    void butterfly(Canvas c){start(0,4);path.cubicTo(-5,-15,-21,-16,-16,-3);path.cubicTo(-14,5,-6,2,-9,8);path.cubicTo(-9,16,-2,11,0,4);path.cubicTo(2,11,9,16,9,8);path.cubicTo(6,2,14,5,16,-3);path.cubicTo(21,-16,5,-15,0,4);draw(c);line(c,0,7,0,-5);}
}
