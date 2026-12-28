"""Exercise the debug build on an empty emulator. All places and GPS fixes are test data."""
import re, subprocess as sp, time, xml.etree.ElementTree as ET
from pathlib import Path

pkg = 'uk.rotorcast.weather'
out = Path('checks')
out.mkdir(exist_ok=True)
def adb(*args):
    return sp.check_output(['adb', *map(str,args)], timeout=40).decode().strip()
def shell(*args): return adb('shell',*args)
def shot(name):
    time.sleep(.5)
    (out/(name+'.png')).write_bytes(sp.check_output(['adb','exec-out','screencap','-p']))
    xml=adb('exec-out','uiautomator','dump','/dev/tty')
    (out/(name+'.xml')).write_text(xml)
    return xml
def seek(text,click=True,timeout=12,prefix=False):
    stop=time.time()+timeout
    while time.time()<stop:
        dump=adb('exec-out','uiautomator','dump','/dev/tty')
        if '</hierarchy>' not in dump: continue
        root=ET.fromstring(dump[:dump.index('</hierarchy>')+12])
        for n in root.iter('node'):
            if text in (n.get('text'),n.get('content-desc'),n.get('class')) or (prefix and n.get('text','').startswith(text)):
                x,y,a,b=map(int,re.findall(r'\d+',n.get('bounds')))
                if click: shell('input','tap',(x+a)//2,(y+b)//2)
                return
    raise AssertionError("Missing "+text)
def weather(name):
    for attempt in range(2):
        try:
            seek('Hourly forecast', False, 35)
            data=shot(name)
            if 'mph' in data and 'Daily peaks' in data:
                print(name, 'loaded weather readings')
                return data
        except AssertionError: pass
        failed=shot(name+'-error')
        if 'Retry · ' not in failed or attempt: break
        seek('Retry · ',prefix=True)
    raise AssertionError('Forecast readings missing for '+name)

def launch():
    shell('am','force-stop',pkg)
    shell('am','start','-W','-n',pkg+'/uk.rotorcast.app.MainActivity')
    seek('Use my location',False)
try:
    shell('input','keyevent','KEYCODE_WAKEUP')
    shell('wm','dismiss-keyguard')
    shell('wm','size','1080x2340')
    shell('wm','density','432')
    for key in ['window_animation_scale','transition_animation_scale','animator_duration_scale']:
        shell('settings','put','global',key,'0')
    print(adb('install','-r','app/build/outputs/apk/debug/app-debug.apk'))
    launch()
    shot('home')
    seek('Tomorrow · ',prefix=True)
    seek('Today · ',prefix=True)
    seek('Today · ',prefix=True)
    seek('Tomorrow · ',prefix=True)
    seek('Tomorrow · ',False,prefix=True)
    seek('DJI Mini 1')
    seek('DJI Mini 5 Pro')
    seek('DJI Mini 5 Pro',False)
    seek('UK checks')
    assert 'planning cap' in shot('guide')
    shell('input','keyevent','KEYCODE_BACK')
    seek('android.widget.EditText')
    shell('input','text','York')
    shell('input','keyevent','KEYCODE_ENTER')
    time.sleep(5)
    data=shot('places')
    if 'York · England' in data: seek('York · England')
    data=weather('town')
    seek('Full day')
    shell('input','swipe',540,1770,540,440,480)
    shot('hours')
    launch()
    seek('DJI Mini 5 Pro',False)
    seek('Use my location')
    shot('permission')
    shell('am','force-stop',pkg)
    for level in ('COARSE','FINE'):
        shell('pm','grant',pkg,'android.permission.ACCESS_'+level+'_LOCATION')
    shell('cmd','location','set-location-enabled','true')
    launch()
    adb('emu','geo','fix','-1.08','53.96')
    seek('Use my location')
    for i in range(4):
        adb('emu','geo','fix','-1.08','53.96')
        time.sleep(1)
    gps=weather('gps')
    assert 'Current location' in gps
    launch()
    seek('android.widget.EditText')
    shell('input','text','B1')
    shell('input','keyevent','KEYCODE_ENTER')
    seek('Choose location',False)
    shot('badinput')
finally:
    log=adb('logcat','-d','-b','crash')
    print(log[-3000:])
    if 'Process: '+pkg in log: raise AssertionError('App crashed')
