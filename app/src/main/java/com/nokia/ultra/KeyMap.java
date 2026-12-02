package com.nokia.ultra;

/** Image coordinates are deliberately independent of Android density. */
final class KeyMap {
    static String at(float x,float y) {
        if (x<0 || x>851 || y<0 || y>1847) return "";
        if (x>=355 && x<=498 && y>=1132 && y<=1246) return "POWER";
        if (x>=40 && x<=298 && y>=1066 && y<=1314) {
            float dx=x-174,dy=y-1188;
            if(dx*dx+dy*dy<48*48) return "OK";
            return Math.abs(dx)>Math.abs(dy)?(dx<0?"LEFT":"RIGHT"):(dy<0?"UP":"DOWN");
        }
        if(x>=28&&x<=94&&y>=418&&y<=660) return "SOFT_LEFT";
        if(x>=24&&x<=94&&y>=667&&y<=878) return "MENU";
        if(x>=760&&x<=821&&y>=419&&y<=538) return "SOFT_RIGHT";
        if(x>=760&&x<=824&&y>=541&&y<=742) return "END";
        if(x>=760&&x<=826&&y>=747&&y<=880) return "CLEAR";
        if(x>=628&&x<=722&&y>=1070&&y<=1154) return "CAMERA";
        if(x>=565&&x<=640&&y>=1142&&y<=1230) return "MENU";
        if(x>=711&&x<=794&&y>=1142&&y<=1230) return "PROFILE";
        if(x>=632&&x<=723&&y>=1225&&y<=1302) return "MEDIA";
        if(x>=95&&x<=752&&y>=1342&&y<=1746) {
            int col=x<309?0:x<538?1:2;
            int row=y<1444?0:y<1545?1:y<1644?2:3;
            return new String[][]{{"1","2","3"},{"4","5","6"},{"7","8","9"},{"*","0","#"}}[row][col];
        }
        return "";
    }
    private KeyMap(){}
}
