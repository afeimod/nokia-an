#!/usr/bin/env python3
"""Redraw the application's S60 menu artwork as transparent, original vectors.

Requires Pillow and CairoSVG: python3 -m pip install Pillow CairoSVG
Run from anywhere: python3 tools/draw-s60-icons.py
Optional: --output PATH --preview /tmp/nokia-check/icons-contact-sheet.png

The reference JPEGs inform silhouettes and material choices only. No source image
is opened, sampled, cropped, embedded or used as a rendering texture. All artwork
below is authored as paths and geometric objects in a 128-unit SVG coordinate
system, rasterized at 4x resolution, then Lanczos downsampled to 128px RGBA.
"""
from __future__ import annotations
import argparse
import io
import json
import math
from pathlib import Path
import cairosvg
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = {
    "信息": "messages.png", "名片夹": "contacts.png", "日历": "calendar.png",
    "影音工具": "media-tools.png", "工具": "tools.png", "连接功能": "connections.png",
    "游戏": "games.png", "备忘录": "notes.png", "浏览器": "browser.png",
    "文件管理": "file-manager.png", "帮助": "help.png", "SIS / Java": "installer.png",
    "程序管理": "app-manager.png", "存储卡": "memory-card.png", "传送": "transfer.png",
    "情景模式": "profiles.png", "设置": "settings.png", "主题模式": "themes.png",
    "目录": "directory.png", "单键拨号": "speed-dial.png", "向导": "wizard.png",
    "定位": "position.png", "导航仪": "compass.png", "标记": "landmarks.png",
    "计算器": "calculator.png", "闹钟": "alarm.png",
    "蓝牙": "bluetooth.png", "红外": "infrared.png", "数据线": "usb.png",
    "调制解调": "modem.png", "连接管理": "connection-manager.png", "设备管理": "device-manager.png",
    "网络电话": "voip.png", "PTT": "ptt.png", "聊天室": "chat.png", "同步处理": "sync.png",
    "多媒体": "multimedia.png", "RealPlyr.": "realplayer.png", "播放器": "music.png",
    "录音器": "recorder.png", "服务": "services.png", "Flash播...": "flash.png",
    "时钟": "clock.png", "相册": "album.png", "视频": "video.png", "照相": "camera.png",
    "贪吃蛇": "snake.png",
    "电子邮件设置": "email-setup.png", "WLAN 状态": "wlan.png", "搜索": "search.png",
    "音乐商店": "music-store.png", "播客": "podcast.png", "三维铃声": "ringtones.png",
    "收音机": "radio.png", "互联网收音机": "web-radio.png", "在线共享": "web-share.png",
    "照相摄像": "camera.png", "RealPlayer": "realplayer.png", "Flash播放": "flash.png",
    "主页设置": "settings.png", "主题字体": "themes.png", "通话背景": "album.png",
}
DEFS = '''
<linearGradient id="silver" x1="0" y1="0" x2=".85" y2="1" gradientUnits="objectBoundingBox"><stop stop-color="#fff"/><stop offset=".28" stop-color="#e7edf0"/><stop offset=".53" stop-color="#adbcc5"/><stop offset=".72" stop-color="#eff5f7"/><stop offset="1" stop-color="#74848e"/></linearGradient>
<linearGradient id="steel" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#dbe7ec"/><stop offset=".45" stop-color="#95a8b5"/><stop offset="1" stop-color="#344a5c"/></linearGradient>
<linearGradient id="blue" x1="0" y1="0" x2=".75" y2="1"><stop stop-color="#c3f7ff"/><stop offset=".28" stop-color="#42b9e9"/><stop offset=".6" stop-color="#0782bc"/><stop offset="1" stop-color="#00437d"/></linearGradient>
<linearGradient id="navy" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#558ef1"/><stop offset=".4" stop-color="#255bcb"/><stop offset="1" stop-color="#102a76"/></linearGradient>
<linearGradient id="green" x1="0" y1="0" x2=".65" y2="1"><stop stop-color="#edffb7"/><stop offset=".25" stop-color="#9ce63b"/><stop offset=".6" stop-color="#44ac08"/><stop offset="1" stop-color="#137327"/></linearGradient>
<linearGradient id="gold" x1="0" y1="0" x2=".7" y2="1"><stop stop-color="#fffed0"/><stop offset=".27" stop-color="#fff550"/><stop offset=".58" stop-color="#edbf04"/><stop offset="1" stop-color="#b76a00"/></linearGradient>
<linearGradient id="orange" x1="0" y1="0" x2=".8" y2="1"><stop stop-color="#ffdb7c"/><stop offset=".25" stop-color="#ff9b03"/><stop offset=".6" stop-color="#f75b00"/><stop offset="1" stop-color="#b52d02"/></linearGradient>
<linearGradient id="red" x1="0" y1="0" x2=".7" y2="1"><stop stop-color="#ffc4a3"/><stop offset=".28" stop-color="#ff4b2c"/><stop offset=".65" stop-color="#df1307"/><stop offset="1" stop-color="#8a150c"/></linearGradient>
<linearGradient id="paper" x1="0" y1="0" x2=".4" y2="1"><stop stop-color="#fff"/><stop offset=".5" stop-color="#f7faf7"/><stop offset="1" stop-color="#cbd8df"/></linearGradient>
<linearGradient id="black" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#89979c"/><stop offset=".4" stop-color="#384b52"/><stop offset="1" stop-color="#17222e"/></linearGradient>
<radialGradient id="globe" cx=".28" cy=".23" r=".85"><stop stop-color="#35c3ff"/><stop offset=".5" stop-color="#004dcb"/><stop offset=".8" stop-color="#052b8c"/><stop offset="1" stop-color="#001944"/></radialGradient>
<radialGradient id="lens" cx=".36" cy=".25" r=".8"><stop stop-color="#9ce9ff"/><stop offset=".25" stop-color="#2982b5"/><stop offset=".6" stop-color="#113d67"/><stop offset=".85" stop-color="#071a34"/><stop offset="1" stop-color="#00678f"/></radialGradient>
<radialGradient id="pearl" cx=".28" cy=".18" r=".9"><stop stop-color="#fff"/><stop offset=".3" stop-color="#d2e4ec"/><stop offset=".65" stop-color="#93b0c2"/><stop offset="1" stop-color="#284c67"/></radialGradient>
<radialGradient id="cyan" cx=".3" cy=".25" r=".85"><stop stop-color="#fff"/><stop offset=".5" stop-color="#c2fbff"/><stop offset="1" stop-color="#52abc4"/></radialGradient>
<clipPath id="earthclip"><circle cx="64" cy="62" r="43"/></clipPath>
'''

def path(d, fill='silver', stroke='#536771', width=1.4, extra=''):
    f = f'url(#{fill})' if fill in {'silver','steel','blue','navy','green','gold','orange','red','paper','black','globe','lens','pearl','cyan'} else fill
    return f'<path d="{d}" fill="{f}" stroke="{stroke}" stroke-width="{width}" stroke-linejoin="round" stroke-linecap="round" {extra}/>'

def rect(x,y,w,h,fill='silver',r=0,stroke='#536771',width=1.4,extra=''):
    f=f'url(#{fill})' if fill in {'silver','steel','blue','navy','green','gold','orange','red','paper','black','globe','lens','pearl','cyan'} else fill
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{f}" stroke="{stroke}" stroke-width="{width}" {extra}/>'

def ellipse(cx,cy,rx,ry,fill='silver',stroke='#536771',width=1.4,extra=''):
    f=f'url(#{fill})' if fill in {'silver','steel','blue','navy','green','gold','orange','red','paper','black','globe','lens','pearl','cyan'} else fill
    return f'<ellipse cx="{cx}" cy="{cy}" rx="{rx}" ry="{ry}" fill="{f}" stroke="{stroke}" stroke-width="{width}" {extra}/>'

def line(d,color='#fff',width=1.5,extra=''):
    return path(d,'none',color,width,extra)

def text(x,y,s,size=35,color='#fff',weight='bold',extra=''):
    return f'<text x="{x}" y="{y}" font-family="DejaVu Sans,sans-serif" font-size="{size}" font-weight="{weight}" fill="{color}" text-anchor="middle" {extra}>{s}</text>'

def group(s,t): return f'<g transform="{t}">{s}</g>'

def star(cx,cy,r1,r2,n=5,rotation=-90,fill='gold'):
    pts=[]
    for i in range(n*2):
        a=math.radians(rotation+i*180/n); r=r1 if i%2==0 else r2
        pts.append((cx+math.cos(a)*r,cy+math.sin(a)*r))
    return path('M'+' L'.join(f'{x:.2f},{y:.2f}' for x,y in pts)+' Z',fill,'#fff6be',2)

def sparkle(x,y,r=6):
    return path(f'M{x},{y-r} Q{x+1},{y-1} {x+r},{y} Q{x+1},{y+1} {x},{y+r} Q{x-1},{y+1} {x-r},{y} Q{x-1},{y-1} {x},{y-r}Z','#e5ffff','none',0)

def folder(color='blue'):
    return path('M17 36 L45 36 L53 28 L78 28 L91 37 L110 43 L105 104 L25 108 L16 97Z','steel','#ebf8ff',1.8)+path('M19 43 L105 45 L100 105 L24 104Z',color,'#e8fbff',1.7)+path('M24 48 L99 50 L98 57 L26 55Z','#fff','none',0,extra='opacity=".28"')

def globe():
    s=ellipse(64,62,44,44,'globe','#9ac6c8',1.5)
    s+='<g clip-path="url(#earthclip)">'
    s+=line('M22 62 Q64 47 106 62 M27 40 Q64 30 101 43 M27 84 Q64 72 101 84 M64 18 Q31 62 64 106 M64 18 Q97 62 64 106','#76b3fa',.7,extra='opacity=".45"')
    # Hand-drawn geographic coastlines keep the miniature globe recognizable.
    s+=path('M24 39 L28 32 L34 30 L37 25 L45 24 L47 28 L55 27 L58 31 L55 36 L49 37 L48 43 L43 47 L41 53 L36 55 L34 50 L29 47 L29 43 L24 44Z M44 53 L48 55 L49 59 L54 60 L56 65 L52 67 L48 62 L45 61Z','green','#79c317',.5)
    s+=path('M53 64 Q58 61 62 65 L67 65 L71 70 L69 76 L66 78 L65 85 L60 90 L59 96 L55 101 L52 97 L53 90 L49 84 L49 77 L46 71 L48 67Z','green','#79c317',.5)
    s+=path('M60 21 L67 19 L72 23 L68 30 L63 32 L59 28Z M72 33 L77 30 L80 26 L85 28 L86 32 L93 32 L97 37 L103 38 L108 45 L105 51 L100 50 L99 56 L95 58 L93 65 L89 64 L87 58 L83 58 L80 52 L75 53 L72 49 L66 49 L64 44 L68 41 L73 42 L76 38 L70 38Z M75 30 L77 25 L79 25 L79 31Z','green','#79c317',.5)
    s+=path('M69 52 L77 51 L83 55 L85 62 L81 67 L80 76 L75 84 L70 79 L68 69 L63 64 L64 57Z M86 70 L88 73 L89 78 L86 79 L84 74Z M95 66 L98 70 L95 73 L92 69Z M89 85 L94 81 L101 82 L105 90 L99 95 L90 94 L85 90Z M105 97 L107 95 L108 99 L106 102Z','green','#79c317',.5)
    s+='</g>'+path('M34 38 Q45 20 68 23','none','#e9ffff',2,extra='opacity=".55"')
    return s

def clock_face(alarm=False):
    s=ellipse(65,68,40,42,'steel','#eafbff',1.9)+ellipse(63,65,35,38,'cyan','#44869b',1.5)
    for i in range(12):
        a=math.radians(i*30-90);x=63+math.cos(a)*29;y=65+math.sin(a)*31
        x2=63+math.cos(a)*(25 if i%3==0 else 27);y2=65+math.sin(a)*(27 if i%3==0 else 29)
        s+=line(f'M{x:.2f} {y:.2f} L{x2:.2f} {y2:.2f}','#166186',2 if i%3==0 else 1.1)
    s+=line('M63 39 L63 65 L80 76','#14466b',3)+line('M63 65 L44 79','#dd351a',1.3)+ellipse(63,65,3.5,3.5,'silver','#245a6d',.7)
    s+=path('M39 43 Q55 24 77 36','none','#fff',2.6,extra='opacity=".65"')
    return s

def phone(x=37,y=26,w=30,h=73,color='silver'):
    s=rect(x+3,y+3,w,h,'steel',5, '#4a6878',1.5)+rect(x,y,w,h,color,4,'#f4ffff',1.5)
    s+=rect(x+5,y+10,w-10,h*.38,'blue',1,'#334d60',1)+line(f'M{x+10} {y+5} L{x+w-9} {y+5}','#6c8798',1.6)
    s+=rect(x+w*.35,y+h*.57,w*.3,6,'silver',1,'#486375',.8)
    for r in range(3):
        for c in range(3):s+=rect(x+5+c*(w-10)/3,y+h*.72+r*6,(w-16)/3,3,'#e9f2f2',.8,'#647e8e',.5)
    return s

def clipboard():
    return path('M33 29 L79 29 L96 42 L94 111 L32 106Z','steel','#fff',1.8)+path('M30 26 L78 26 L81 103 L29 99Z','paper','#82939e',1.4)+rect(40,20,28,12,'gold',2,'#8a7a18',1.1)+ellipse(54,20,5,5,'gold','#82772a',1)+ellipse(54,20,1.7,1.7,'#fff','none',0)+''.join(line(f'M38 {y} L72 {y+1}','#91a7b2',1.7) for y in (46,57,68,79,90))

def music_note():
    return path('M69 22 L100 13 L100 78 L91 88 L82 85 L83 77 L92 71 L92 34 L73 40 L73 91 L62 101 L49 98 L48 89 L57 82 L64 83 L64 27Z','orange','#a63f00',1.1)+path('M68 28 L96 20 L96 29 L68 37Z','#ffc54e','none',0)+ellipse(59,91,12,8,'orange','#c44200',1.1)

def filmstrip():
    s=path('M25 23 L73 24 L82 34 L80 100 L27 97Z','steel','#e5f6fb',1.5)+rect(27,23,43,73,'black',2,'#c6d2d6',1.4)
    for y in (28,43,58,73,88):
        s+=rect(30,y,6,9,'paper',1,'none',0)+rect(61,y,6,9,'paper',1,'none',0)
    for y in (32,53,74):s+=rect(40,y,17,17,'#cedfe2',1,'#a0b4c0',.8)
    return s

def mapbase():
    s=path('M24 50 L49 43 L70 52 L100 42 L111 101 L84 111 L60 101 L22 111Z','green','#e8ffd0',2)
    s+=path('M24 50 L49 43 L60 101 L22 111Z','#67b51b','#ebffc5',1)+path('M70 52 L100 42 L111 101 L84 111Z','#9add38','#ebffc5',1)
    s+=line('M27 68 L104 61 M25 89 L108 82 M36 47 L42 105 M60 48 L71 106 M87 47 L98 106','#eaffd3',2)
    s+=line('M23 98 L52 71 L81 86 L102 57','#fff584',5)
    return s


def make_icons():
    icons={}
    # Core applications: sculpted objects, with no enclosing tile.
    icons['messages']=path('M23 44 L97 31 L110 41 L109 99 L33 110 L20 99Z','steel','#f0ffff',2)+path('M20 40 L96 29 L102 91 L27 103Z','paper','#56758c',1.5)+path('M21 41 L62 70 L97 30','none','#788f9d',2)+path('M26 101 L51 70 M102 90 L72 65','none','#afbdc5',1.3)+path('M28 48 L34 91 L44 89 L39 48Z','blue','#d7fbff',.8)
    icons['contacts']=path('M28 20 L86 17 L100 28 L102 104 L37 112 L25 100Z','steel','#edffff',1.8)+path('M26 20 L84 17 L89 102 L29 107Z','blue','#d5f9ff',1.6)+path('M30 21 L39 20 L42 105 L31 106Z','navy','#376f9e',1)+path('M89 29 L100 30 L100 44 L90 44Z','gold','#d7e5e4',.8)+path('M90 48 L101 47 L101 61 L91 62Z','green','#d7e5e4',.8)+ellipse(62,49,13,14,'paper','#477c9d',1.1)+path('M43 88 L43 82 Q44 64 62 64 Q80 63 82 80 L83 86Z','paper','#477c9d',1.1)+line('M44 27 L78 25','#b8edff',1.2)
    s=path('M28 29 L89 22 L105 35 L101 107 L31 113 L20 102Z','steel','#e8ffff',1.8)+path('M22 27 L87 20 L92 102 L27 108Z','paper','#718c9c',1.5)+path('M22 28 L87 21 L89 43 L24 49Z','silver','#7793a2',1)
    for x in (35,52,70):s+=path(f'M{x} 37 L{x-1} 18 Q{x-1} 11 {x+3} 13 L{x+4} 31','none','#445c6d',4)+path(f'M{x} 35 L{x-1} 18 Q{x-1} 14 {x+2} 15','none','#fff',1.8)
    s+=text(58,91,'30',44,'#c92a17','normal',extra='transform="rotate(-5 58 91)"')+line('M31 53 L83 47','#d7bcb1',1)
    icons['calendar']=s
    icons['media-tools']=filmstrip()+group(music_note(),'translate(8 7) scale(.9)')
    icons['tools']=folder('blue')+group(path('M42 18 Q28 29 35 45 L74 86 L89 73 L49 35 Q55 20 42 18 L43 31 L34 34 L30 24 Q25 43 39 49 L80 91 Q89 94 94 86 Q99 78 91 72 L51 35 L49 21Z','silver','#405e6b',1.5),'translate(8 6) scale(.9)')
    icons['connections']=group(phone(28,32,28,68),'rotate(-8 42 66)')+group(phone(77,29,27,68),'rotate(8 89 62)')+path('M37 22 Q64 2 91 23 L82 21 L83 30 Q65 16 48 29Z','green','#eaffc9',1.3)+path('M86 105 Q63 122 40 106 L49 107 L48 98 Q66 110 77 98Z','blue','#c9faff',1.3)
    icons['games']=path('M25 44 Q15 55 12 84 Q11 102 26 103 Q36 102 45 87 L84 87 Q94 101 106 100 Q119 98 114 78 L108 49 Q106 41 96 40 L36 40Z','silver','#eaffff',2)+path('M23 49 Q41 41 49 51 L80 51 Q92 42 105 49 L110 72 Q89 66 82 81 L46 81 Q36 69 18 80Z','navy','#93bbd4',1.1)+path('M31 54 L40 54 L40 63 L48 63 L48 72 L40 72 L40 80 L31 80 L31 72 L22 72 L22 63 L31 63Z','black','#d2e3e8',1)+ellipse(92,59,5,5,'red','#642623',.8)+ellipse(101,70,5,5,'gold','#6b6020',.8)+ellipse(83,72,5,5,'green','#34694f',.8)+rect(55,67,16,5,'steel',2,'#dbefff',.6)+line('M32 45 L51 45 M80 45 L96 45','#fff',1.4)
    s=path('M29 19 L87 19 L100 32 L100 106 L28 109 L22 101 L22 27Z','steel','#ecffff',1.6)+path('M23 18 L83 18 L94 30 L94 101 L23 103Z','paper','#879aa4',1.4)+path('M83 18 L83 32 L95 31Z','silver','#8498a4',1)
    for y in (40,51,62,73,84,95):s+=line(f'M37 {y} L80 {y}','#9cbdce',1.5)
    for y in (28,44,60,76,92):s+=ellipse(25,y,5,2.5,'steel','#eaffff',.6)
    s+=path('M55 104 L93 49 L105 56 L67 112 L52 117Z','gold','#957238',1)+path('M93 49 L99 41 Q102 39 107 43 L112 47 Q114 49 111 53 L105 59Z','red','#8d4842',1)+path('M55 104 L67 112 L52 117Z','#e5c7a1','#957238',.8)+path('M52 117 L54 109 L59 114Z','#36434a','none',0)
    icons['notes']=s
    icons['browser']=globe()
    icons['file-manager']=path('M31 20 L91 17 L104 28 L102 108 L37 112 L25 102Z','steel','#eaffff',1.8)+path('M26 19 L89 16 L91 103 L28 107Z','blue','#e4fbff',1.6)+rect(37,29,42,28,'paper',2,'#456d85',1.2)+rect(39,65,42,29,'paper',2,'#456d85',1.2)+path('M48 38 L67 37 L67 45 L49 46Z','steel','#6d8b9a',1)+path('M49 75 L69 74 L69 82 L49 83Z','steel','#6d8b9a',1)+line('M33 23 L83 21','#e7ffff',1)
    icons['help']=path('M17 34 Q40 17 63 32 Q89 17 110 34 L108 105 Q88 92 64 108 Q38 94 18 106Z','steel','#f3ffff',1.7)+path('M15 29 Q37 14 61 28 L62 100 Q39 88 17 100Z','paper','#4c8195',1.4)+path('M64 29 Q87 15 109 30 L106 100 Q85 88 64 101Z','blue','#397d9d',1.4)+line('M62 29 L64 102','#496b7e',2)+text(85,78,'?',45,'#fff')+line('M25 40 L49 36 M25 52 L50 48 M25 65 L50 62 M26 78 L51 77','#9ab2bb',1.4)
    icons['installer']=path('M23 54 L63 37 L106 51 L105 99 L64 118 L24 102Z','gold','#ba8c32',1.5)+path('M64 71 L106 51 L105 99 L64 118Z','orange','#bb8436',1.2)+path('M23 54 L64 71 L64 118 L24 102Z','#dcb86b','#bd8b32',1.2)+path('M23 54 L11 40 L50 26 L63 38 L77 24 L117 39 L106 51 L64 71Z','paper','#caad71',1.3)+path('M57 17 L57 52 L45 47 L64 74 L84 46 L72 51 L72 17Z','green','#eaffc1',1.8)+line('M73 82 L95 73 M73 90 L95 81','#e8c682',1.1)
    # Reference tools page.
    s=''
    for x,y,w,h in ((20,18,27,43),(56,30,29,46),(29,70,29,37),(64,82,29,30)):
        s+=path(f'M{x} {y} L{x+w} {y+2} L{x+w+8} {y+8} L{x+w+8} {y+h} L{x+7} {y+h+2} L{x} {y+h-4}Z','steel','#e5f9ff',1.5)+rect(x,y,w,h,'blue',3,'#f4ffff',1.8)+path(f'M{x+3} {y+3} L{x+w-3} {y+5} L{x+w-3} {y+13} L{x+3} {y+11}Z','#c1f3ff','none',0,extra='opacity=".55"')
    icons['app-manager']=s
    icons['memory-card']=path('M28 24 L86 24 L105 43 L105 106 L91 111 L27 100Z','steel','#ecffff',1.9)+path('M22 20 L79 22 L95 40 L95 104 L23 94Z','black','#d6e3e7',2)+path('M25 23 L77 26 L91 42 L91 99 L27 91Z','#4c585f','#8b9da8',.6)+path('M79 25 L92 41 L84 42 L77 32Z','steel','#5f727e',1)+''.join(rect(79,y,8,12,'gold',.4,'#bd960d',.7) for y in (47,63,79))+line('M28 27 L73 29','#b2c4cb',1.3)
    icons['transfer']=group(phone(21,49,29,60),'rotate(-9 35 79)')+group(phone(80,49,27,61),'rotate(8 93 79)')+ellipse(66,35,20,23,'green','#f1ffdc',1.8)+path('M62 16 Q80 21 75 39 Q73 50 60 56 Q66 44 62 38 Q56 32 62 16Z','blue','#eaffff',1.4)+path('M43 72 Q62 54 83 71 L76 72 L75 80 Q61 68 51 83Z','green','#eaffdc',1.4)
    icons['profiles']=path('M21 56 L21 38 Q23 20 44 18 L47 49 Q35 56 21 56Z','red','#fff',2.4)+path('M57 20 Q93 19 101 48 L70 56 Q65 42 57 43Z','gold','#fff',2.4)+path('M73 66 L105 61 Q104 96 76 108 L68 79Z','gold','#fff',2.4)+path('M24 68 L54 67 L58 108 Q25 105 24 68Z','gold','#fff',2.4)+line('M32 35 Q35 27 41 27 M72 27 Q89 33 92 43','#fff',1.8)
    icons['settings']=path('M43 15 Q20 21 19 44 Q20 59 35 66 L73 108 Q82 119 94 110 Q106 102 95 90 L55 51 Q61 36 52 24 L49 41 L38 43 L28 33 L31 20 Q36 16 43 15Z','silver','#405663',1.7)+path('M33 22 Q23 34 27 46 Q29 56 40 59 L81 105','none','#fff',2.5)+path('M51 58 L91 101','none','#637681',3)+ellipse(86,103,3.5,3.5,'steel','#ebffff',1)
    blue_mask=path('M17 25 L68 31 L65 67 Q62 94 43 100 Q23 84 20 62Z','blue','#d6fbff',2)+path('M27 43 Q35 36 43 46 L40 51 Q32 44 27 48Z','paper','#2e88ad',.8)+path('M48 48 Q55 42 61 49 L59 54 Q54 49 49 54Z','paper','#2e88ad',.8)+path('M32 73 Q45 60 57 76 Q47 69 32 77Z','navy','#dafaff',1)
    gold_mask=path('M60 31 L111 25 L108 65 Q106 92 84 109 Q64 94 62 70Z','gold','#fff7c6',2)+path('M69 48 Q76 40 83 47 L82 52 Q75 47 69 53Z','paper','#c3a431',.8)+path('M91 45 Q98 38 105 44 L104 49 Q97 43 91 50Z','paper','#c3a431',.8)+path('M73 72 Q86 86 102 68 Q92 99 80 87Z','#fff8dc','#c79a24',1.2)
    icons['themes']=blue_mask+gold_mask
    s=''
    for x,y,c in ((24,20,'navy'),(41,25,'steel'),(60,31,'blue')):
        s+=path(f'M{x} {y} L{x+27} {y+3} L{x+36} {y+11} L{x+34} {y+74} L{x+7} {y+71} L{x} {y+61}Z',c,'#d5e8ed',1.4)+path(f'M{x+4} {y+4} L{x+13} {y+5} L{x+16} {y+68} L{x+7} {y+66}Z','silver','#708b9c',.7)
    s+=path('M70 46 L93 42 L94 85 L73 91Z','gold','#fffbd5',1.4)+line('M78 51 L80 83','#faffd1',1.8)
    icons['directory']=s
    icons['speed-dial']=path('M24 70 Q27 42 53 27 Q78 13 106 29 L91 46 Q72 38 55 51 Q40 61 40 81Z','blue','#4faee4',1.4)+path('M38 42 Q29 48 25 63 L37 71 Q48 59 56 56Z','navy','#95d9f4',1.2)+path('M76 32 Q89 29 102 34 L93 47 Q83 47 75 44Z','navy','#95d9f4',1.2)+path('M40 99 L40 71 L77 71 L89 82 L89 111 L49 111Z','steel','#f2ffff',1.7)+path('M43 74 L77 75 L77 106 L43 106Z','black','#304b5c',1)+path('M51 99 L69 83 L61 83 L61 78 L78 78 L78 96 L72 96 L72 89 L55 104Z','paper','#fff',.6)
    icons['wizard']=path('M17 77 Q5 47 33 20 M19 101 Q7 86 13 69 M94 99 Q118 73 105 46','none','#2bb0da',3,extra='stroke-dasharray="3 6"')+star(64,64,47,21)+path('M64 18 L64 62 L20 50 L51 72 L36 106 L64 85 L93 105 L78 72 L111 49 L73 49Z','none','#fff6a5',1)+sparkle(22,24,8)+sparkle(107,89,7)+sparkle(19,95,5)+sparkle(101,30,5)
    icons['position']=mapbase()+path('M60 17 L88 72 L67 66 L49 91 L47 66 L28 68Z','blue','#d8faff',2)+path('M60 17 L61 62 L47 66 L28 68Z','gold','#ffffd7',1.3)+line('M58 28 L53 56','#fff',1.4)
    s=ellipse(69,66,41,47,'steel','#eaffff',1.8)+ellipse(63,63,39,45,'cyan','#26637b',1.7)
    for i in range(12):
        a=math.radians(i*30-90);s+=line(f'M{63+30*math.cos(a):.2f} {63+36*math.sin(a):.2f} L{63+25*math.cos(a):.2f} {63+30*math.sin(a):.2f}','#245e73',1.3)
    s+=path('M43 91 L60 59 L84 30 L69 67Z','red','#243948',1.1)+path('M43 91 L60 59 L69 67Z','black','#284757',1)+ellipse(64,63,4,4,'silver','#385a66',1)+text(61,31,'N',9,'#174365')+path('M39 38 Q49 22 66 24','none','#fff',2.2)
    icons['compass']=s
    s=mapbase()
    for x,y,sc in ((35,34,1),(89,23,.9),(79,75,.75)):
        s+=group(path('M0 0 L0 31','none','#56616b',3)+ellipse(0,0,7,7,'red','#fcdbbd',1),f'translate({x} {y}) scale({sc})')
    icons['landmarks']=s
    s=path('M31 19 L88 16 L104 31 L103 109 L33 114 L23 100Z','steel','#eaffff',1.8)+path('M24 19 L85 17 L91 104 L27 109Z','silver','#5f7c8f',1.5)+path('M35 29 L76 27 L79 53 L36 55Z','black','#627f89',1)+path('M39 32 L73 31 L75 49 L40 51Z','#d0e8af','#83a4a6',.8)+text(61,46,'128',13,'#456a58','normal')
    for r in range(4):
        for c in range(4):s+=rect(36+c*12,65+r*9,8,6,'orange' if c==3 else 'paper',1,'#728e9b',.7)
    icons['calculator']=s
    icons['alarm']=path('M37 27 L45 14 M85 25 L92 14','none','#c9d8df',5)+group(ellipse(0,0,20,10,'silver','#eaffff',1.3),'translate(36 26) rotate(-34)')+group(ellipse(0,0,20,10,'silver','#eaffff',1.3),'translate(90 25) rotate(33)')+path('M39 100 L32 113 M88 100 L95 112','none','#b6cbd4',6)+clock_face(True)+rect(59,13,9,7,'silver',2,'#e3f6ff',1)
    # Connectivity page.
    icons['bluetooth']=ellipse(64,64,35,51,'navy','#7a9be3',1.2)+path('M58 21 L85 45 L66 64 L85 84 L58 107 L58 73 L42 88 L36 80 L54 64 L36 46 L42 38 L58 55Z','#fff','#d5edff',.7)+path('M65 36 L65 54 L74 45Z M65 74 L65 92 L75 83Z','navy','none',0)+path('M40 39 Q46 24 59 21','none','#8db9ff',1.6)
    icons['infrared']=path('M43 46 L61 35 L68 44 L69 74 L53 87 L40 74Z','steel','#edffff',1.7)+ellipse(43,65,13,22,'red','#f4ffff',2)+ellipse(40,61,7,15,'#d7210b','none',0)+path('M76 47 Q85 63 77 79 M89 36 Q105 62 90 91 M103 23 Q126 62 106 104','none','#ef220c',7)+path('M74 47 Q82 62 75 78 M87 36 Q101 62 87 90 M101 23 Q122 62 103 103','none','#ff7960',1.3)
    icons['usb']=path('M20 50 L34 52 L34 64 L19 62 Q9 61 11 54 Q13 50 20 50Z','steel','#e5f7ff',1.5)+path('M31 36 L83 37 L90 48 L89 91 L33 87Z','silver','#dcecf2',1.8)+path('M82 42 L109 46 L109 84 L89 86Z','steel','#e6f7fc',1.5)+path('M91 48 L106 50 L106 78 L91 78Z','paper','#6d8a99',1)+rect(94,53,4,7,'black',0,'none',0)+rect(101,54,3,7,'black',0,'none',0)+path('M55 76 L55 49 M55 50 L50 56 M55 50 L61 56 M55 68 L67 63 L67 56 M55 62 L43 58 L43 52','none','#747d7b',2.6)+ellipse(55,77,3,3,'#7e8584','none',0)+rect(64,52,6,6,'#7e8584',0,'none',0)+path('M40 48 L46 48 L43 52Z','#7e8584','none',0)+line('M36 40 L78 41','#fff',1.5)
    s=path('M29 61 L29 35 L41 18 L95 18 L96 66Z','steel','#eaffff',1.5)+path('M34 60 L36 28 L88 27 L85 64Z','paper','#8a9ba5',1.1)
    for y in (35,42,49):s+=line(f'M43 {y} L80 {y}','#91a4ac',1.4)
    s+=path('M17 58 L89 63 L109 76 L106 108 L24 111 L13 98 L13 68Z','silver','#e9faff',1.8)+path('M14 71 L91 75 L91 109 L24 109 L14 99Z','steel','#5c7889',1)+path('M25 80 L64 82 L64 101 L25 98Z','black','#dce9ee',1)
    for r in range(2):
        for c in range(4):s+=rect(29+c*8,83+r*8,5,5,'paper',.5,'none',0)
    s+=ellipse(76,88,3,3,'green','#395c63',.7)+line('M19 64 L85 68','#fff',1.4)
    icons['modem']=s
    icons['connection-manager']=clipboard()+path('M78 86 L97 86 L97 104 L113 104 M97 104 L97 115 M86 113 L107 113','none','#1780bb',4)+ellipse(79,85,5,5,'blue','#e2fbff',1)+ellipse(113,104,5,5,'blue','#e2fbff',1)
    icons['device-manager']=clipboard()+group(phone(81,68,27,51),'rotate(4 95 95)')
    icons['voip']=group(globe(),'translate(-6 -4) scale(.96)')+path('M22 105 Q30 67 78 67 L73 54 L116 63 L86 90 L86 77 Q51 78 34 109Z','gold','#d9ec9c',1.6)+line('M34 96 Q49 72 78 72','#fff5af',1.4)
    s=''
    for x,y in ((18,35),(70,35)):
        s+=rect(x+4,y+4,34,72,'steel',4,'#e9fbff',1.3)+rect(x,y,34,72,'silver',4,'#f1ffff',1.4)+rect(x+5,y+7,24,39,'black',2,'#718998',.8)
        for r in range(5):
            for c in range(4):s+=ellipse(x+9+c*5.3,y+12+r*6.5,1,1,'#b0c5cf','none',0)
        for r in range(3):
            for c in range(3):s+=rect(x+6+c*8,y+51+r*5,5,3,'paper',.4,'#6e8898',.5)
        s+=path(f'M{x+27} {y} L{x+27} {y-15}','none','#b6cbd6',4)
    icons['ptt']=s
    icons['chat']=path('M18 26 L70 28 Q79 29 79 39 L79 65 Q79 73 69 74 L45 74 L30 87 L31 73 L21 73 Q13 71 13 62 L13 35Z','gold','#fdf7c0',1.8)+path('M60 48 L103 51 Q114 52 114 64 L114 87 Q114 97 104 97 L102 112 L87 97 L66 95 Q57 94 57 85 L57 58Z','gold','#fff5c1',1.8)+line('M24 42 L64 43 M24 52 L60 53 M71 66 L103 69 M72 77 L100 79','#b78c02',2.1)+path('M20 31 L69 33 M65 53 L104 57','none','#fffad1',1.5)
    icons['sync']=path('M26 67 Q10 35 42 20 L42 10 L67 30 L42 50 L42 39 Q28 49 40 64Z','green','#f1ffcd',2)+path('M75 22 Q112 24 108 62 L119 62 L98 90 L77 64 L89 64 Q94 42 74 40Z','blue','#e6faff',2)+path('M92 94 Q63 123 34 98 L25 105 L22 72 L55 75 L46 83 Q65 103 82 83Z','silver','#e8faff',2)+line('M25 46 Q25 28 42 24 M92 28 Q105 37 104 55 M77 104 Q54 114 38 96','#fff',1.6)
    # Media page, faithful object identities from the original S60 references.
    icons['multimedia']=filmstrip()+group(music_note(),'translate(4 5) scale(.94)')
    icons['realplayer']=ellipse(63,59,51,33,'blue','#00689c',2)+ellipse(63,56,44,27,'navy','#b6f2ff',1.4)+path('M37 45 Q55 35 78 39 Q89 40 87 49 Q85 57 70 61 L65 73 L52 77 L58 62 L47 60 L49 52 L59 53 L62 45Z','paper','#e9ffff',.8)+path('M44 81 L55 87 L75 76','none','#134b7c',2)+line('M28 43 Q56 21 90 42','#ddfbff',1.6)
    icons['music']=music_note()+ellipse(97,91,23,25,'steel','#f5ffff',1.5)+ellipse(95,89,19,21,'paper','#8ca5aa',1)+path('M89 77 L106 89 L89 102Z','green','#6f9e50',1.1)
    icons['recorder']=path('M47 76 L63 88 L30 114 L17 116 L22 102Z','silver','#2f485b',1.6)+path('M50 78 L57 84 L25 111 L22 109Z','#e9faff','none',0)+path('M48 72 L59 57 L75 68 L64 85Z','steel','#5d747d',1)+group(ellipse(0,0,23,29,'black','#adbfc7',1.7),'translate(73 43) rotate(40)')+path('M65 20 Q75 15 85 23','none','#c1d1d6',2)+path('M53 51 Q67 59 77 66','none','#a5bac2',1.3)
    icons['services']=globe()
    icons['flash']=ellipse(65,64,46,48,'pearl','#223f55',1.8)+ellipse(57,57,29,34,'#ffffff','none',0,extra='opacity=".16"')+path('M88 32 Q67 24 60 44 L58 52 L48 52 L45 64 L55 64 L48 89 Q46 96 37 94 L35 103 Q61 111 67 87 L73 64 L84 64 L87 52 L76 52 L78 45 Q80 40 88 42Z','#fff','#365568',1.8)+path('M38 30 Q57 14 79 23','none','#edf9ff',1.5)
    icons['clock']=path('M32 21 L94 23 L106 35 L103 108 L38 111 L25 100Z','steel','#e9ffff',1.8)+path('M27 19 L91 22 L92 102 L29 106Z','blue','#e9ffff',1.6)+group(clock_face(),'translate(4 7) scale(.87)')
    icons['album']=group(path('M18 23 L97 23 L97 96 L18 96Z','paper','#7191a3',1.6)+rect(24,30,67,58,'blue',0,'#fff',1)+ellipse(72,44,9,9,'gold','none',0)+path('M25 81 L45 50 L64 73 L78 59 L90 83Z','green','#e5fbdc',1),'rotate(-10 59 60)')+group(path('M26 34 L108 34 L108 109 L26 109Z','paper','#5c8193',1.6)+rect(33,41,68,59,'blue',0,'#fff',1)+ellipse(83,55,9,9,'gold','none',0)+path('M33 92 L54 62 L74 84 L89 70 L101 94Z','green','#e5fbdc',1),'rotate(5 67 72)')
    s=path('M20 43 L106 43 L106 108 L20 108Z','black','#d4e7ef',1.7)+rect(25,47,76,55,'navy',1,'#405f74',1)+path('M53 57 L83 76 L53 96Z','paper','#b6d8df',1.3)
    s+=group(rect(17,21,88,23,'silver',1,'#d3e8ef',1.8)+''.join(path(f'M{x} 21 L{x+14} 21 L{x+3} 44 L{x-11} 44Z','black','#697b85',.4) for x in (34,61,88)),'rotate(-12 20 43)')+ellipse(23,44,3,3,'silver','#486471',.8)
    icons['video']=group(s,'translate(0 6)')
    s=path('M17 42 L40 41 L48 28 L78 28 L86 40 L108 42 L116 52 L113 102 L19 104 L12 94 L12 53Z','steel','#e6f8ff',1.8)+path('M13 47 L108 47 L109 96 L17 98Z','silver','#6c8a9c',1.4)+rect(21,54,22,12,'paper',1,'#6c8a9c',1)+rect(86,53,16,9,'blue',1,'#6c8a9c',1)+ellipse(65,74,27,28,'steel','#3f596c',1.8)+ellipse(64,73,22,23,'black','#e8fbff',1.4)+ellipse(64,73,17,18,'lens','#1a263a',1.2)+ellipse(59,67,7,6,'#8cdbf2','none',0,extra='opacity=".7"')+ellipse(69,80,5,5,'#405fa9','none',0)+rect(50,22,22,7,'black',2,'#a7bfc9',1)+line('M23 50 L42 50','#fff',1.6)
    icons['camera']=s
    icons['snake']=path('M29 38 Q26 21 43 21 L90 21 Q108 22 107 40 L105 57 Q104 70 89 70 L54 70 Q42 70 43 82 Q44 96 60 95 L89 95','none','#266b1c',23)+path('M28 36 Q28 22 44 22 L88 22 Q103 23 102 39 L101 54 Q101 65 88 65 L52 65 Q37 66 37 83 Q38 102 58 102 L88 102','none','#88cf31',18)+path('M33 31 Q34 25 45 26 L87 26 Q97 27 97 37 M47 75 Q42 88 53 94 L83 95','none','#d9fca0',3)+ellipse(94,98,17,13,'green','#2e7225',1.4)+ellipse(98,93,4,4,'paper','#2d5b26',.6)+ellipse(99,93,1.8,2.5,'#132a11','none',0)+path('M108 102 L118 102 L122 97 M118 102 L122 107','none','#e93128',2)+ellipse(28,91,10,12,'red','#f4b28b',1)+path('M27 80 Q26 73 33 70','none','#725f24',2.4)+path('M29 78 Q34 67 40 75 Q35 82 29 78Z','green','#2e7225',.7)
    icons['email-setup'] = (ellipse(64, 64, 53, 42, 'paper', '#8297ad', 3)
                            + text(64, 86, '@', 75, '#24496d'))
    icons['wlan'] = ''.join(rect(x,y,39,39,'navy',4,'#cbebff',3)
                             for x in (19,70) for y in (19,70))
    icons['search'] = (line('M74 74 L109 109','#d7e9f4',22) + line('M74 74 L109 109','#27568a',16)
                       + ellipse(51,51,40,40,'silver','#ebfbff',2)
                       + ellipse(51,51,32,32,'cyan','#527791',3) + sparkle(39,37,13))
    icons['music-store'] = (line('M15 34 L28 34 L42 92 H100','#374657',10)
                            + line('M15 34 L28 34 L42 92 H100','#d8e6ed',6)
                            + path('M31 47 H105 L97 81 H39 Z','silver','#3c5767',2)
                            + line('M48 50 V78 M65 50 V78 M82 50 V78 M37 63 H99','#54687a',2)
                            + ''.join(ellipse(x,105,9,9,'black','#d3e3f1',2) for x in (48,91))
                            + group(music_note(),'translate(44 1) scale(.68)'))
    waves = 'M26 76 A45 45 0 1 1 102 76 M40 67 A29 29 0 1 1 88 67'
    icons['podcast'] = (line(waves,'#e2f1ff',14) + line(waves,'#283b53',9)
                        + ellipse(64,51,13,13,'steel','#2a3b57',3)
                        + path('M46 83 C42 64 86 64 82 83 L75 111 Q64 121 53 111 Z','black','#dbf3ff',2))
    icons['ringtones'] = (group(music_note(),'translate(-38 0) scale(1.03)')
                          + group(music_note(),'translate(38 37) scale(.76) rotate(15 65 60)'))
    icons['radio'] = (line('M89 44 L20 13','#3f4c59',7) + line('M89 44 L20 13','#f5fcff',3)
                      + rect(14,39,100,69,'silver',6,'#344859',3)
                      + rect(22,48,84,17,'black',1) + line('M28 58 H99','#80dded',3)
                      + line('M75 49 V64','#ff4520',4)
                      + ''.join(line(f'M24 {y} H72','#334453',3) for y in range(74,101,6))
                      + ellipse(92,87,13,13,'steel','#303e54',2))
    icons['web-radio'] = (group(globe(),'translate(-4 16) scale(.83)')
                          + ellipse(80,60,10,23,'black','#b8dcff',2)
                          + line('M92 34 Q110 60 92 86 M103 23 Q128 60 103 97','#28374f',7))
    icons['web-share'] = (globe() + group(icons['album'],'translate(52 53) scale(.61)')
                          + path('M30 61 H42 V91 H55 V61 H67 L48 35 Z','paper','#314560',2))
    for name in ('podcast', 'web-radio', 'ringtones', 'web-share'):
        icons[name] = group(icons[name], 'translate(6 6) scale(.90625)')
    return icons


def svg(art):
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="128" height="128" viewBox="0 0 128 128"><defs>{DEFS}</defs>{art}</svg>'


def preview_sheet(output, preview):
    entries=list(MANIFEST.items()); columns=8; rows=math.ceil(len(entries)/columns)
    cell_w,cell_h=150,165
    image=Image.new('RGB',(columns*cell_w,rows*cell_h),(22,48,67))
    draw=ImageDraw.Draw(image)
    try:font=ImageFont.truetype('DejaVuSans.ttf',12)
    except OSError:font=ImageFont.load_default()
    for index,(label,filename) in enumerate(entries):
        x=(index%columns)*cell_w;y=(index//columns)*cell_h
        # Checkerboard is preview-only. Individual deliverable files remain RGBA.
        for yy in range(y+4,y+132,8):
            for xx in range(x+11,x+139,8):
                col=(46,73,90) if ((xx-x-11)//8+(yy-y-4)//8)%2 else (37,63,80)
                draw.rectangle((xx,yy,xx+7,yy+7),fill=col)
        icon=Image.open(output/filename).convert('RGBA')
        image.paste(icon,(x+11,y+4),icon)
        title=Path(filename).stem
        draw.text((x+cell_w/2,y+140),title,anchor='mm',font=font,fill='#effbff')
    preview.parent.mkdir(parents=True,exist_ok=True)
    image.save(preview)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output',type=Path,default=ROOT/'app/src/main/assets/icons')
    parser.add_argument('--preview',type=Path,default=Path('/tmp/nokia-check/icons-contact-sheet.png'))
    args=parser.parse_args();args.output.mkdir(parents=True,exist_ok=True)
    icons=make_icons()
    expected={Path(v).stem for v in MANIFEST.values()}
    if set(icons)!=expected:raise RuntimeError(f'Artwork mismatch: missing={expected-set(icons)}, unused={set(icons)-expected}')
    summary=[]
    for name,art in icons.items():
        raster=cairosvg.svg2png(bytestring=svg(art).encode('utf-8'),output_width=512,output_height=512)
        image=Image.open(io.BytesIO(raster)).convert('RGBA').resize((128,128),Image.Resampling.LANCZOS)
        # Fully transparent pixels have no hidden RGB matte.
        pixels=image.get_flattened_data() if hasattr(image,'get_flattened_data') else image.getdata()
        image.putdata([(0,0,0,0) if p[3]==0 else p for p in pixels])
        filename=args.output/f'{name}.png';image.save(filename,optimize=True)
        alpha=image.getchannel('A');alpha_values=alpha.tobytes()
        transparent=sum(1 for p in alpha_values if p==0)
        partial=sum(1 for p in alpha_values if 0<p<255)
        if alpha.getextrema()!=(0,255) or partial==0:raise RuntimeError(f'Alpha validation failed: {name}')
        edges=[alpha.getpixel((x,y)) for x in range(128) for y in (0,127)]+[alpha.getpixel((x,y)) for y in range(128) for x in (0,127)]
        if any(edges):raise RuntimeError(f'Outline reaches a canvas edge: {name}')
        summary.append({'file':filename.name,'mode':image.mode,'size':list(image.size),'alpha':list(alpha.getextrema()),'transparent_pixels':transparent,'antialiased_pixels':partial,'bounds':list(alpha.getbbox())})
    # Keep entries maintained by other modules (including the vector console icon).
    catalog = args.output/'manifest.json'
    manifest = json.loads(catalog.read_text()) if catalog.exists() else {}
    manifest.update(MANIFEST)
    catalog.write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    preview_sheet(args.output,args.preview)
    report=args.preview.parent/'icons-validation.json'
    report.write_text(json.dumps({'count':len(summary),'menu_labels':len(MANIFEST),'icons':summary},ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps({'icons':len(summary),'labels':len(MANIFEST),'output':str(args.output),'preview':str(args.preview),'validation':str(report)},ensure_ascii=False,indent=2))

if __name__=='__main__':main()
