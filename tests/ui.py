"""Exercise the bundled frontend against the real Java workspace using private, synthetic data."""
import argparse
import base64
from urllib.parse import urlsplit, parse_qsl
import json
import mimetypes
from zipfile import ZipFile
import os
from pathlib import Path
import shutil
import subprocess
import sys
from playwright.sync_api import sync_playwright, expect
from reportlab.pdfgen import canvas

root = Path(__file__).resolve().parents[1]
os.chdir(root)
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--apk', type=Path, help='Load the HTML, JS, CSS, fonts and PDF libraries from a signed build')
options = parser.parse_args()
package = ZipFile(options.apk) if options.apk else None
out = root / 'build' / 'screens'
out.mkdir(parents=True, exist_ok=True)
pdf = root / 'build/test-document.pdf'
doc = canvas.Canvas(str(pdf))
for i in [1, 2]:
    doc.bookmarkPage('section'+str(i))
    doc.addOutlineEntry('Section '+str(i),'section'+str(i))
    doc.drawString(72,740,'Yunjian offline reading, section '+str(i))
    doc.showPage()
doc.save()
process = subprocess.Popen([sys.executable, 'tools/build.py', '--serve'], stdin=subprocess.PIPE,
                            stdout=subprocess.PIPE, text=True, encoding='utf-8')
host = 'https://appassets.androidplatform.net'
dist = (root / 'dist').resolve()
errors = []


def api(route, payload):
    obj = dict(route=route, **json.loads(payload))
    process.stdin.write(json.dumps(obj) + '\n')
    process.stdin.flush()
    reply = process.stdout.readline()
    assert reply
    return reply


def assets(route):
    url = route.request.url
    if not url.startswith(host + '/'):
        return route.abort()
    if url.startswith((host+'/api/wordImage?',host+'/api/image?')):
        service = 'testWordImage' if '/wordImage?' in url else 'testImage'
        params = dict(parse_qsl(urlsplit(url).query))
        data = json.loads(api(service, json.dumps({'params': params})))['result']
        return route.fulfill(body=base64.b64decode(data['image']), content_type='image/png')
    if url.startswith(host+'/api/pdfFile?'):
        return route.fulfill(path=pdf,content_type='application/pdf')
    path = (dist / url[len(host)+1:].split('?')[0]).resolve()
    if dist not in path.parents or (not package and not path.is_file()):
        return route.fulfill(status=404)
    headers = {'X-Content-Type-Options':'nosniff', 'Referrer-Policy':'no-referrer',
               'Content-Security-Policy': "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; "
               "style-src 'self' 'unsafe-inline'; connect-src 'self' blob:; worker-src 'self' blob:; "
               "font-src 'self' blob: data:; img-src 'self' data: blob:; frame-src 'none'; "
               "base-uri 'none'; frame-ancestors 'none'; object-src 'none'; form-action 'none'"}
    if package:
        try:
            data = package.read('assets/' + path.relative_to(dist).as_posix())
        except KeyError:
            return route.fulfill(status=404)
        mime = mimetypes.guess_type(str(path))[0] or 'application/octet-stream'
        return route.fulfill(body=data, content_type=mime, headers=headers)
    route.fulfill(path=path,headers=headers)


def exercise_book(page, btn, shot, back):
    """Check the transition from shelf to an illustrated article and a two-hunk commit."""
    rid = json.loads(api('testChapters', '{}'))['result']['repo']
    def service(route, body=None, **params):
        reply = json.loads(api(route, json.dumps({'params': dict(repo=rid, **params), 'body': body or {}})))
        assert 'result' in reply, reply
        return reply['result']
    def git(action, **options):
        return service('git', dict(action=action, **options))['result']
    def select(state):
        return dict(head=state['head'], branch=state['branch'],
                    files=[r for r in state['changes'] if r['path']=='01.md'])
    git('commit', message='记录水温', **select(git('status')))
    current = service('text',path='01.md')
    current['text'] = current['text'].replace('上午记录', '上午水温 22 度').replace('下午记录', '下午水温 24 度')
    service('save',current)
    page.keyboard.press('Control+k')
    page.get_by_label('查找文件的仓库').select_option(rid)
    page.get_by_label('搜索仓库',exact=True).fill('01.md')
    btn('01.md').tap()
    expect(page.locator('.photo-page img')).to_be_visible()
    assert page.locator('.photo-page img').evaluate('async img=>{await img.decode();return img.naturalWidth>0}')
    shot('spread')
    btn('排版设置').tap()
    btn('随正文').tap()
    btn('完成').tap()
    expect(page.locator('.photo-page')).to_have_count(0)
    expect(page.locator('.paper .lead-figure img')).to_be_visible()
    btn('排版设置').tap()
    btn('书页首图').tap()
    btn('完成').tap()
    expect(page.locator('.photo-page img')).to_be_visible()
    btn('下一篇').tap()
    expect(page.locator('.current-doc')).to_contain_text('02.md')
    expect(page.locator('.jb-riff')).to_have_count(0)
    expect(page.locator('.reading-view')).to_contain_text('观测 2')
    page.emulate_media(reduced_motion='reduce')
    btn('上一篇').tap()
    expect(page.locator('.current-doc')).to_contain_text('01.md')
    expect(page.locator('.jb-riff')).to_have_count(0)
    btn('分栏').tap()
    sep=page.get_by_role('separator',name='调整分栏宽度')
    sep.press('ArrowRight')
    expect(sep).to_have_attribute('aria-valuenow','53')
    btn('阅读').tap()
    page.set_viewport_size(dict(width=390,height=790))
    expect(page.locator('.mobile-plate img')).to_be_visible()
    expect(btn('分栏')).to_have_count(0)
    btn('查看插图').tap()
    expect(page.locator('.image-scroll img')).to_be_visible()
    back()
    expect(page.locator('.mobile-plate img')).to_be_visible()
    btn('返回目录').tap()
    page.locator('.contents-head button').filter(has_text='图片').tap()
    expect(btn('水温.png')).to_be_visible()
    btn('Git 同步').tap()
    btn('查看改动 01.md').tap()
    btn('纳入这处改动').tap()
    btn('下一处改动').tap()
    btn('本次跳过这处改动').tap()
    check = page.get_by_role('checkbox',name='选择 01.md',exact=True)
    expect(check).to_have_js_property('indeterminate',True)
    btn('查看改动 02.md').tap()
    btn('刷新 Git 状态').tap()
    btn('查看改动 01.md').tap()
    expect(check).to_have_js_property('indeterminate',True)
    expect(btn('纳入这处改动')).to_have_attribute('aria-pressed','true')
    btn('下一处改动').tap()
    expect(btn('本次跳过这处改动')).to_have_attribute('aria-pressed','true')
    page.locator('#gs-message').fill('补充上午水温')
    shot('git-phone')
    btn('提交所选文件').tap()
    expect(page.locator('.gs-success')).to_contain_text('跳过',timeout=20000)
    btn('提交历史').tap()
    expect(page.locator('.gs-in')).to_contain_text('上午水温')
    expect(page.locator('.gs-in')).not_to_contain_text('下午水温')
    back()
    btn('查看改动 01.md').tap()
    expect(page.locator('.gs-in')).to_contain_text('下午水温')
    btn('关闭 Git 同步').tap()
    state=git('status')
    assert state['recent'][0]['subject']=='补充上午水温'
    assert git('diff',**select(state))['plus']==1
    assert service('text',path='01.md')['text']==current['text']
    page.set_viewport_size(dict(width=1024,height=720))
    page.locator('.contents-head button').filter(has_text='文档').tap()
    btn('编辑 01.md').tap()
    btn('分栏').tap()
    expect(sep).to_have_attribute('aria-valuenow','53')
    back()
    back()
    expect(btn('打开目录 随手记')).to_be_visible()



def exercise_access(page, btn, shot, back):
    """No credentials in the test bridge. Exercise cancel, retry, switch and disconnect."""
    page.set_viewport_size(dict(width=1024, height=625))
    btn('添加仓库').tap()
    field = page.get_by_placeholder('owner/repository 或 GitHub HTTPS 地址')
    field.fill('demo/coast')
    btn('连接 GitHub').tap()
    expect(page.locator('.hub-dialog input')).to_have_count(0)
    shot('access')
    btn('输入令牌').tap()
    expect(btn('输入令牌')).to_be_enabled()
    btn('输入令牌').tap()
    expect(field).to_have_value('demo/coast')
    expect(btn('浏览已授权仓库')).to_be_visible()
    shot('add')
    btn('检查仓库').tap()
    expect(page.locator('.repo-pass')).to_contain_text('demo/coast')
    expect(page.locator('.repo-pass')).to_contain_text('私有')
    btn('换个地址').tap()
    btn('浏览已授权仓库').tap()
    expect(btn('添加 demo/coast')).to_be_visible()
    back()
    btn('云笺设置与更新').tap()
    btn('GitHub 仓库访问').tap()
    expect(page.locator('.hub-dialog')).to_contain_text('@notebook')
    btn('更换令牌').tap()
    expect(page.locator('.hub-dialog')).to_contain_text('@coastal-reader')
    expect(page.locator('.hub-dialog input')).to_have_count(0)
    for w,h in [(320,568),(1024,625)]:
        page.set_viewport_size(dict(width=w,height=h))
        assert page.locator('.hub-dialog').evaluate('el=>el.scrollWidth<=el.clientWidth+1')
    shot('account')
    btn('断开连接').tap()
    back()
    expect(btn('更换令牌')).to_be_visible()
    btn('断开连接').tap()
    btn('确认断开').tap()
    expect(btn('输入令牌')).to_be_visible()
    expect(page.locator('.hub-dialog')).not_to_contain_text('@coastal-reader')
    back()
    back()
    expect(btn('打开目录 随手记')).to_be_visible()


def exercise_motion(page, btn, shot, back):
    """Opening, early reversal, reduced motion, reading anchors, keyboard and dock/drawer."""
    page.emulate_media(reduced_motion='no-preference')
    page.set_viewport_size(dict(width=1024,height=625))
    opening = btn('打开目录 随手记')
    rid = opening.get_attribute('data-book')
    body = '# 环湾步道\n\n'+'\n\n'.join('## 第 %d 站\n\n%s' % (i,'沿着海边的长堤向东走，远处有一艘船。'*16) for i in range(1,24))
    data = json.loads(api('create',json.dumps({'params':{'repo':rid},'body':{'path':'长文.md','text':body}})))
    assert 'result' in data, data
    # Start on a fresh page so a persisted collapse from the previous test
    # cannot mask the default tablet layout.
    page.evaluate("id=>localStorage.removeItem('yj:repo.'+id+'.sidebar')", rid)
    page.reload()
    opening.wait_for()
    page.evaluate("""() => {
      const real=Element.prototype.animate
      window.hinge=[]
      Element.prototype.animate=function(frames,timing){
        const a=real.apply(this,arguments)
        if (this.classList.contains('fo-lid')) {
          window.hinge.push(a)
          if (window.hinge.length===1) {a.pause();a.currentTime=185}
        }
        return a
      }
    }""")
    opening.tap()
    expect(page.locator('.fo-lid')).to_be_attached()
    assert page.evaluate('window.hinge.length') == 1
    assert page.locator('.fo-motion').get_attribute('aria-hidden') == 'true'
    back()
    expect(opening).to_be_visible()
    expect(page.locator('.fo-motion')).to_have_count(0)
    expect(page.locator('.lifted,.turning,.fo-directory')).to_have_count(0)
    opening.tap()
    expect(btn('长文.md')).to_be_visible()
    expect(page.locator('.fo-motion')).to_have_count(0)
    assert page.evaluate('window.hinge.length') == 2
    btn('长文.md').tap()
    sidebar=page.locator('.sidebar')
    expect(sidebar).to_be_visible()
    expect(btn('大纲')).to_have_attribute('aria-pressed','true')
    section=page.locator('.outline-row').filter(has_text='第 11 站')
    section.tap()
    expect(section).to_have_attribute('aria-current','location')
    expect(page.get_by_role('progressbar',name='本篇阅读进度')).to_be_visible()
    visible = """async () => {
      const check=()=>{
      const box=document.querySelector('.reading-view')
      const top=box.getBoundingClientRect().top
      const row=[...box.querySelectorAll('h2')].find(el=>el.getBoundingClientRect().top>=top-2)
      return row?.textContent.includes('第 11 站')&&row.getBoundingClientRect().top-top<80
      }
      const until=performance.now()+3500
      do {
        await new Promise(done=>requestAnimationFrame(done))
        if(check())return true
      } while(performance.now()<until)
      return false
    }"""
    assert page.evaluate(visible)
    btn('收起侧边栏').tap()
    expect(sidebar).to_be_hidden()
    assert page.evaluate(visible)
    btn('打开文件和大纲').tap()
    assert page.evaluate(visible)
    btn('文件').tap()
    expect(sidebar.locator('[aria-current=page]')).to_have_count(1)
    btn('添加书签 长文.md').tap()
    btn('仅看书签').tap()
    expect(sidebar.locator('.tree-row').filter(has_text='长文.md')).to_have_count(1)
    btn('查看全部文件').tap()
    btn('分栏').tap()
    panes=page.locator('.panes')
    assert panes.evaluate("""p=>['.source','.reading-view'].every(q=>p.querySelector(q).clientWidth>=339)""")
    # The narrow half of a split must keep every toolbar button whole.
    expect(btn('更多格式')).to_be_visible()
    assert page.locator('.md-tools').evaluate("el=>el.scrollWidth<=el.clientWidth+1")
    editor=page.locator('.cm-content')
    editor.focus()
    page.keyboard.press('Control+Home')
    page.keyboard.press('End')
    page.keyboard.press('Shift+ArrowLeft')
    btn('更多格式').tap()
    page.locator('.format-grid').get_by_role('button',name='行内代码').tap()
    expect(editor).to_contain_text('环湾步`道`')
    page.keyboard.press('Control+z')
    expect(editor).to_contain_text('环湾步道')
    btn('写作').tap()
    expect(btn('更多格式')).to_have_count(0)
    editor.focus()
    page.keyboard.press('Control+Home')
    page.keyboard.press('End')
    page.keyboard.insert_text(' X')
    btn('阅读').tap()
    btn('写作').tap()
    page.keyboard.insert_text('Y')
    expect(editor).to_contain_text('环湾步道 XY')
    page.keyboard.press('Control+z')
    expect(editor).not_to_contain_text('环湾步道 XY')
    if btn('保存').count(): btn('保存').tap()
    btn('阅读').tap()
    btn('大纲').tap()
    section.tap()
    assert page.evaluate(visible)
    page.set_viewport_size(dict(width=390,height=780))
    expect(sidebar).to_be_hidden()
    expect(btn('分栏')).to_have_count(0)
    page.keyboard.press('Control+k')
    search=page.get_by_placeholder('搜索文件',exact=True)
    expect(search).to_be_focused()
    search.fill('长文')
    page.set_viewport_size(dict(width=390,height=460))
    expect(sidebar).to_be_visible()
    expect(search).to_have_value('长文')
    page.set_viewport_size(dict(width=390,height=780))
    btn('大纲').tap()
    section.tap()
    expect(sidebar).to_be_hidden()
    assert page.evaluate(visible)
    page.set_viewport_size(dict(width=1024,height=625))
    expect(sidebar).to_be_visible()
    assert page.evaluate(visible)
    btn('返回目录').tap()
    expect(btn('继续阅读')).to_be_visible()
    btn('返回我的仓库').tap()
    expect(opening).to_be_visible()
    expect(btn('继续阅读')).to_be_visible()
    btn('继续阅读').tap()
    expect(btn('阅读')).to_have_attribute('aria-pressed','true')
    assert page.evaluate(visible)
    btn('文件').tap()
    expect(btn('移除书签 长文.md')).to_be_visible()
    btn('移除书签 长文.md').tap()
    back()
    back()
    expect(opening).to_be_visible()
    count=page.evaluate('window.hinge.length')
    btn('云笺设置与更新').tap()
    toggle=page.get_by_role('switch',name='界面动效')
    toggle.tap()
    expect(toggle).to_have_attribute('aria-checked','false')
    back()
    opening.tap()
    expect(btn('长文.md')).to_be_visible()
    assert page.evaluate('window.hinge.length')==count
    back()
    btn('云笺设置与更新').tap()
    toggle.tap()
    back()
    page.emulate_media(reduced_motion='reduce')
    opening.tap()
    expect(btn('长文.md')).to_be_visible()
    assert page.evaluate('window.hinge.length')==count
    back()
    expect(opening).to_be_visible()


def exercise(browser):
    page = browser.new_page(viewport={'width':1280,'height':800}, has_touch=True, device_scale_factor=1,
                            locale='zh-CN', is_mobile=True)
    page.set_default_timeout(12000)
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.on('console', lambda m: print(m.text[:200],flush=True) if m.type == 'error' else None)
    page.route('**/*', assets)
    page.expose_function('testBridge', api)
    page.add_init_script("""window.Yunjian={
        appearance(){},homeReady(){
          document.documentElement.dataset.homeMounted=String(!!document.querySelector('.jb-library'))
        },
        call(id,route,body){
          if(route==='updateNow')window.lastUpdate=JSON.parse(body).body
          window.testBridge(route,body).then(data=>window.yunjianReply(id,data))
        }
    }""")
    btn = lambda t: page.get_by_role('button',name=t,exact=True)
    shot = lambda name: page.screenshot(path=out/(name+'.png'),animations='disabled')
    def back(): page.evaluate('window.yunjianBack()')
    def updates():
        btn('云笺设置与更新').tap()
        btn('版本与更新').tap()
    def to_shelf():
        btn('返回目录').tap()
        btn('返回我的仓库').tap()
    def stash():
        btn('更多操作').tap()
        btn('返回我的仓库').first.tap()
        btn('暂存草稿').tap()
    def manage():
        btn('搜索仓库或文件').tap()
        expect(page.locator('.shelf-results')).to_be_visible()
    try:
        page.goto(host+'/index.html',timeout=60000)
        btn('打开目录 随手记').wait_for(timeout=30000)
        expect(page.locator('html')).to_have_attribute('data-home-mounted','true')
        page.evaluate('document.fonts.ready')
        shot('home')
        assert page.evaluate('window.lastUpdate===undefined')
        for attempt in range(2):
            updates()
            expect(page.get_by_text('发现新版本 1.2.1')).to_be_visible()
            expect(page.get_by_role('link', name='下载更新')).to_have_count(0)
            shot('update')
            btn('立即更新').tap()
            expect(page.locator('dialog[open]')).to_have_count(0)
            assert page.evaluate('window.lastUpdate') == {'versionCode': 10201}
            assert len(page.context.pages) == 1
            page.reload()
            btn('打开目录 随手记').wait_for()
            expect(page.locator('html')).to_have_attribute('data-home-mounted','true')
        btn('更换封面').tap()
        btn('版式研究').tap()
        expect(page.locator('.jb-unit .jb-cover')).to_have_attribute('data-skin','1')
        btn('收藏仓库').tap()
        btn('收藏').tap()
        expect(btn('取消收藏')).to_be_visible()
        btn('书架').tap()
        btn('窗边日光').tap()
        page.reload()
        expect(btn('窗边日光')).to_have_attribute('aria-pressed','true')
        expect(page.locator('.jb-unit .jb-cover')).to_have_attribute('data-skin','1')
        btn('更换封面').tap()
        btn('海岸慢车').tap()
        expect(btn('取消收藏')).to_be_visible()
        btn('流动彩光').tap()
        btn('海湾晴空').tap()
        btn('切换为网格').tap()
        expect(page.locator('.jb-gridcard')).to_have_count(1)
        btn('切换为书架').tap()
        btn('打开目录 随手记').tap()
        btn('搜索文件').tap()
        page.get_by_label('文件名或路径').fill('观察')
        expect(page.locator('.dir-row')).to_have_count(1)
        back()
        expect(page.locator('.dir-row')).to_have_count(5)
        shot('directory')
        btn('观察笔记.docx').tap(timeout=10000)
        book = page.get_by_label('Word 阅读区')
        expect(book).to_contain_text('云笺文档示例')
        expect(book.locator('table').first).to_be_visible()
        expect(book.locator('script,iframe,object,a')).to_have_count(0)
        expect(btn('保存')).to_have_count(0)
        expect(page.get_by_role('link',name='导出原文件',exact=True)).to_be_visible()
        expect(page.locator('.word-mode')).to_contain_text('只读')
        expect(book.locator('img').first).to_have_js_property('complete',True)
        assert book.locator('img').first.evaluate("im => im.naturalWidth > 0 && im.src.startsWith(location.origin+'/api/wordImage?')")
        shot('word')
        btn('查找').tap()
        search = page.get_by_placeholder('在文中查找')
        search.fill('记录水面温度与风向')
        expect(page.locator('.find-line')).to_contain_text('1 / 1')
        assert page.locator('.word-paper mark.match-now').all_text_contents() == ['记录','水面温度','与风向']
        search.fill('温度')
        expect(page.locator('.word-paper mark.match-now')).to_have_text(['温度'])
        btn('下一个匹配').tap()
        expect(page.locator('.find-line')).to_contain_text('2 /')
        btn('关闭查找').tap()
        expect(page.locator('.word-paper mark')).to_have_count(0)
        btn('增大字号').tap()
        expect(page.locator('.size-label')).to_have_text('18 px')
        btn('减小字号').tap()
        btn('放大文档插图').first.tap()
        btn('放大插图').tap()
        expect(btn('重置插图大小')).to_contain_text('150%')
        back()
        expect(page.locator('dialog[open]')).to_have_count(0)
        btn('打开大纲').tap()
        expect(page.locator('.outline-row').first).to_be_visible()
        page.locator('.outline-row').last.tap()
        btn('文件').tap()
        btn('收起侧边栏').tap()
        for width,height in [(800,1280),(360,740),(1280,800)]:
            page.set_viewport_size({'width':width,'height':height})
            expect(book).to_be_visible()
            assert book.evaluate('el=>el.scrollWidth<=el.clientWidth+1')
            assert page.locator('.status').evaluate('el=>el.scrollWidth<=el.clientWidth+1')
            if width==800: shot('word-portrait')
        btn('打开文件和大纲').tap()
        btn('原始记录.DOC').tap()
        expect(book).to_contain_text('云笺旧版文档')
        expect(book).not_to_contain_text('HYPERLINK')
        expect(book).not_to_contain_text('已删除已隐藏')
        expect(page.locator('.word-mode')).to_contain_text('正文预览')
        expect(btn('写作')).to_have_count(0)
        btn('受损样本.docx').tap()
        expect(page.locator('.center-state')).to_contain_text('文档为空或不完整')
        expect(page.get_by_role('link',name='导出原文件',exact=True)).to_be_visible()
        page.locator('button[title="sample.pdf"]').first.tap(timeout=4500)
        btn('下一页').tap()
        btn('提取本页文字').tap()
        expect(page.locator('.extract')).to_contain_text('section 2',timeout=10000)
        btn('关闭文字面板').tap()
        page.locator('button[title="README.md"]').first.tap()
        btn('收起侧边栏').tap()
        btn('分栏').tap()
        editor = page.locator('.cm-content')
        expect(editor).to_be_visible()
        editor.focus()
        page.keyboard.press('Control+End')
        page.keyboard.insert_text('\n## 平板上的第一份笔记\n\n离线写作和版本管理。\n')
        expect(page.locator('.current-doc .dot-mark')).to_be_visible()
        btn('保存').tap()
        expect(page.locator('.current-doc .dot-mark')).to_have_count(0)
        page.evaluate('document.fonts.ready')
        shot('editor')
        btn('更多操作').tap()
        btn('保存历史').tap()
        expect(page.locator('.history-list button')).to_have_count(1)
        back()
        btn('Git 同步').tap()
        btn('查看改动 README.md').tap()
        expect(page.locator('.gs-in').first).to_be_visible()
        page.locator('#gs-message').fill('在平板上写下第一份笔记')
        shot('git')
        btn('提交所选文件').tap()
        expect(page.locator('.gs-success')).to_be_visible(timeout=20000)
        btn('提交历史').tap()
        expect(page.locator('.git-columns')).to_contain_text('在平板上写下第一份笔记')
        expect(page.locator('.gs-in').first).to_be_visible()
        back()
        expect(btn('查看改动 README.md')).to_have_count(0)
        expect(btn('查看改动 sample.pdf')).to_be_visible()
        btn('关闭 Git 同步').tap()
        btn('返回目录').tap()
        btn('新建文档').first.tap()
        page.get_by_placeholder('例如 README.md 或 main.py').fill('main.py')
        btn('创建文件').tap()
        expect(page.locator('.current-doc')).to_contain_text('main.py')
        editor.focus()
        page.keyboard.insert_text('print("Hello, 云笺")')
        expect(page.locator('.current-doc .dot-mark')).to_be_visible()
        stash()
        btn('打开目录 随手记').wait_for()
        page.reload()
        btn('继续编辑').tap()
        expect(editor).to_contain_text('Hello, 云笺')
        btn('保存').tap()
        expect(page.locator('.current-doc .dot-mark')).to_have_count(0)
        to_shelf()
        btn('添加仓库').tap()
        btn('本地新建').tap()
        page.get_by_placeholder('例如  读书笔记').fill('读书笔记')
        btn('创建并打开').tap()
        expect(page.locator('.current-doc')).to_contain_text('README')
        to_shelf()
        btn('打开目录 读书笔记').wait_for()
        btn('添加仓库').tap()
        page.get_by_placeholder('owner/repository 或 GitHub HTTPS 地址').fill('https://github.com/demo/journal.git')
        btn('检查仓库').tap()
        btn('克隆并打开').tap()
        btn('收起窗口').tap()
        updates()
        expect(btn('立即更新')).to_be_disabled()
        back()
        page.reload()
        btn('查看进度').tap()
        shot('cancel-download')
        btn('取消下载').tap()
        expect(page.get_by_text('已取消下载，本次临时文件已清理')).to_be_visible()
        expect(page.locator('.jb-unit[title="demo/journal"]')).to_have_count(0)
        btn('添加仓库').tap()
        page.get_by_placeholder('owner/repository 或 GitHub HTTPS 地址').fill('demo/journal')
        btn('检查仓库').tap()
        btn('克隆并打开').tap()
        btn('分栏').tap(timeout=25000)
        expect(editor).to_contain_text('示例仓库')
        editor.focus()
        page.keyboard.press('Control+End')
        page.keyboard.insert_text('\n平板端修改\n')
        btn('保存').tap()
        expect(page.locator('.current-doc .dot-mark')).to_have_count(0)
        btn('Git 同步').tap()
        expect(page.locator('.gs-status')).to_contain_text('有未提交的改动')
        expect(btn('拉取更新')).to_be_disabled()
        page.locator('#gs-message').fill('平板端修改')
        btn('提交所选文件').tap()
        expect(page.locator('.gs-status')).to_contain_text('有提交待推送')
        btn('推送到 GitHub').tap()
        expect(page.locator('.gs-target')).to_contain_text('demo/journal')
        expect(page.locator('.gs-review-list')).to_contain_text('README.md')
        shot('push')
        btn('确认推送').tap()
        expect(page.locator('.gs-status')).to_contain_text('已与 GitHub 同步')
        btn('关闭 Git 同步').tap()
        assert json.loads(api('testOtherDevice', '{}'))['result']['received']
        btn('Git 同步').tap()
        expect(page.locator('.gs-status')).to_contain_text('有更新可拉取')
        btn('拉取更新').tap()
        expect(page.locator('.gs-review-list')).to_contain_text('README.md')
        btn('确认拉取').tap()
        expect(page.locator('.gs-status')).to_contain_text('已与 GitHub 同步')
        btn('关闭 Git 同步').tap()
        expect(editor).to_contain_text('另一台设备的更新')
        expect(editor).to_contain_text('平板端修改')
        btn('更多操作').tap()
        btn('深色模式').tap()
        shot('dark')
        btn('更多操作').tap()
        btn('浅色模式').tap()
        to_shelf()
        expect(page.locator('.jb-unit')).to_have_count(3)
        covers=page.locator('.jb-unit .jb-cover').evaluate_all('els=>els.map(e=>e.dataset.skin)')
        assert len(set(covers))==3, covers
        btn('下一本').tap()
        expect(btn('打开目录 读书笔记')).to_be_visible()
        btn('上一本').tap()
        expect(btn('打开目录 demo/journal')).to_be_visible()
        manage()
        for width,height in [(800,1280),(640,760),(412,866),(360,716),(320,568),(1280,800)]:
            page.set_viewport_size({'width':width,'height':height})
            assert page.locator('.jb-library').evaluate("""async e => {
              await new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(done)))
              return e.scrollWidth<=e.clientWidth+1 && e.scrollHeight<=e.clientHeight+1
            }"""), 'shelf overflow after rotation at '+str(width)
            assert page.locator('.search-item').first.evaluate("""row => {
              for (const selector of ['button:first-child', '.remove-action']){
                const box=row.querySelector(selector).getBoundingClientRect()
                const button=document.elementFromPoint(box.x+box.width/2,box.y+box.height/2)?.closest('button')
                if(button!==row.querySelector(selector))return false
              }
              return true
            }"""), 'open and remove must have separate hit areas at ' + str(width)
            if width==800:
                back()
                shot('portrait')
                manage()
        btn('从本机删除 读书笔记').tap()
        expect(page.locator('.removal-size')).to_be_visible()
        expect(btn('从本机删除')).to_be_disabled()
        expect(page.get_by_text('这是纯本地仓库。删除后无法从 GitHub 恢复。')).to_be_visible()
        btn('取消').tap()
        if not page.locator('dialog[open]').count(): manage()
        btn('打开 读书笔记').wait_for()
        btn('打开 demo/journal').tap()
        btn('编辑 README.md').tap()
        btn('分栏').tap()
        editor.focus()
        page.keyboard.press('Control+End')
        page.keyboard.insert_text('不要恢复此草稿')
        stash()
        manage()
        repo_id = page.evaluate("JSON.parse(localStorage.getItem('yj:recent-project'))")
        page.evaluate("""id=>{
          localStorage.setItem('git:message:'+id,'sample')
          localStorage.setItem('draft:other:README.md','unrelated')
        }""", repo_id)
        btn('从本机删除 demo/journal').tap()
        expect(page.get_by_text('有 1 份未保存的草稿。')).to_be_visible()
        expect(btn('从本机删除')).to_be_disabled()
        shot('remove-local')
        page.get_by_role('checkbox').check()
        btn('从本机删除').tap()
        expect(page.locator('dialog[open]')).to_have_count(0)
        manage()
        expect(btn('打开 demo/journal')).to_have_count(0)
        expect(btn('打开 读书笔记')).to_be_visible()
        expect(btn('打开 随手记')).to_be_visible()
        assert page.evaluate("""id=>Object.keys(localStorage).every(k=>!k.includes(id)) &&
          !localStorage.getItem('yj:recent-project') && localStorage.getItem('draft:other:README.md')==='unrelated'""",repo_id)
        back()
        btn('添加仓库').tap()
        page.get_by_placeholder('owner/repository 或 GitHub HTTPS 地址').fill('demo/journal')
        btn('检查仓库').tap()
        btn('克隆并打开').tap()
        btn('分栏').tap(timeout=20000)
        expect(editor).to_contain_text('另一台设备的更新',timeout=20000)
        expect(editor).not_to_contain_text('不要恢复此草稿')
        to_shelf()
        updates()
        expect(page.get_by_text('已是最新版本')).to_be_visible()
        expect(btn('立即更新')).to_have_count(0)
        btn('检查更新').tap()
        expect(page.get_by_role('alert')).to_contain_text('暂时无法检查更新')
        expect(btn('立即更新')).to_have_count(0)
        btn('检查更新').tap()
        expect(btn('立即更新')).to_be_enabled()
        page.locator('.hub-dialog .dialog-actions').get_by_text('关闭',exact=True).tap()
        assert page.evaluate('window.lastUpdate===undefined')
        exercise_book(page, btn, shot, back)
        exercise_access(page, btn, shot, back)
        exercise_motion(page, btn, shot, back)
        assert not errors, errors
        print('PASS:', (str(options.apk) if package else 'dist'), 'Word DOCX, DOC, image, search, outline, export fallback, in-app update, retry, current version, cancel and restart clone, delete and reclone, isolated draft cleanup, PDF, offline edit, history, diff, selective commit, draft recovery, new project, clone, push and pull from a second checkout, 6 viewport sizes, cover, favorite, all 3 backgrounds, chapters, image spread, splitter, partial commit, history, account, book motion, reading anchors and responsive sidebar')
    except Exception:
        try:
            shot('failure')
            print(page.locator('body').inner_text()[:700],errors,flush=True)
        except Exception as capture:
            print('Unable to capture diagnostic screenshot:', str(capture)[:300], flush=True)
        raise


try:
    with sync_playwright() as p:
        browser=p.chromium.launch(executable_path=shutil.which('chromium'),headless=True)
        exercise(browser)
        browser.close()
finally:
    if package:
        package.close()
    process.stdin.close()
    process.wait(timeout=25)
