"""Android-only frameless boundary doubles shared by extracted Shell JVM tests."""
from pathlib import Path
import re

JAVA = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/nokia/ultra'


def support(host, viewport=False):
    # Keep production geometry/input implementations; replace only Android view/preferences.
    for name in ('FramelessLayout', 'ExternalGamepad'):
        text = (JAVA / (name + '.java')).read_text()
        text = re.sub(r'^package[^;]+;\s*', '', text)
        text = re.sub(r'^import[^;]+;\s*', '', text, flags=re.M)
        host += '\n' + text.replace('public final class ' + name, 'final class ' + name)
    host = host.replace('FramelessLayout.decode(\n        getPreferences(0).getString("frameless-layout-v1", ""))', 'new FramelessLayout()')
    host = host.replace('final FramelessView framelessView;', 'final FramelessView framelessView = new FramelessView();')
    host += '\nfinal class FramelessView { void invalidate(){} void setVisibility(int v){} void measure(int w,int h){} void layout(int l,int t,int r,int b){} void bringToFront(){} }\n'
    if not viewport:
        host = host.replace('class Shell extends ViewGroup {', 'class Shell extends ViewGroup { int getWidth(){return 1080;} int getHeight(){return 1920;}')
    host = host.replace('static final class Handset {', 'static final class Handset { boolean isFrameless(){return false;}')
    return host
