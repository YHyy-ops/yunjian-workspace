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
    if url.startswith(host+'/api/wordImage?'):
        params = dict(parse_qsl(urlsplit(url).query))
        data = json.loads(api('testWordImage', json.dumps({'params': params})))['result']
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


def exercise(browser):
    page = browser.new_page(viewport={'width':1280,'height':800}, has_touch=True, device_scale_factor=1,
                            locale='zh-CN', is_mobile=True)
    page.set_default_timeout(12000)
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.on('console', lambda m: print(m.text[:200],flush=True) if m.type == 'error' else None)
    page.route('**/*', assets)
    page.expose_function('testBridge', api)
    page.add_init_script("""window.Yunjian={
        appearance(){},homeReady(){window.homeMounted=!!document.querySelector('.home')},
        call(id,route,body){
          if(route==='updateNow')window.lastUpdate=JSON.parse(body).body
          window.testBridge(route,body).then(data=>window.yunjianReply(id,data))
        }
    }""")
    btn = lambda t: page.get_by_role('button',name=t,exact=True)
    shot = lambda name: page.screenshot(path=out/(name+'.png'),animations='disabled')
    def back(): page.evaluate('window.yunjianBack()')
    try:
        page.goto(host+'/index.html',timeout=60000)
        btn('打开 随手记').wait_for(timeout=30000)
        page.wait_for_function('window.homeMounted === true')
        page.evaluate('document.fonts.ready')
        shot('home')
        assert page.evaluate('window.lastUpdate===undefined')
        for attempt in range(2):
            btn('版本与更新').tap()
            expect(page.get_by_text('发现新版本 1.1.0')).to_be_visible()
            expect(page.get_by_role('link', name='下载更新')).to_have_count(0)
            shot('update')
            btn('立即更新').tap()
            expect(page.locator('dialog[open]')).to_have_count(0)
            assert page.evaluate('window.lastUpdate') == {'versionCode': 10100}
            assert len(page.context.pages) == 1
            page.reload()
            btn('打开 随手记').wait_for()
            page.wait_for_function('window.homeMounted === true')
        btn('打开 随手记').tap()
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
        for width,height in [(800,1280),(360,740),(1280,800)]:
            page.set_viewport_size({'width':width,'height':height})
            expect(book).to_be_visible()
            assert book.evaluate('el=>el.scrollWidth<=el.clientWidth+1')
            assert page.locator('.status').evaluate('el=>el.scrollWidth<=el.clientWidth+1')
            if width==800: shot('word-portrait')
        btn('原始记录.DOC').tap()
        expect(book).to_contain_text('云笺旧版文档')
        expect(book).not_to_contain_text('HYPERLINK')
        expect(book).not_to_contain_text('已删除已隐藏')
        expect(page.locator('.word-mode')).to_contain_text('正文预览')
        expect(btn('编辑')).to_have_count(0)
        btn('受损样本.docx').tap()
        expect(page.locator('.center-state')).to_contain_text('文档为空或不完整')
        expect(page.get_by_role('link',name='导出原文件',exact=True)).to_be_visible()
        page.locator('button[title="sample.pdf"]').first.tap(timeout=4500)
        btn('下一页').tap()
        btn('提取本页文字').tap()
        expect(page.locator('.extract')).to_contain_text('section 2',timeout=10000)
        btn('关闭文字面板').tap()
        page.locator('button[title="README.md"]').first.tap()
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
        back()
        page.locator('#gs-message').fill('在平板上写下第一份笔记')
        shot('git')
        btn('提交所选文件').tap()
        expect(page.locator('.gs-entry').first).to_contain_text('在平板上写下第一份笔记',timeout=20000)
        expect(btn('查看改动 README.md')).to_have_count(0)
        expect(btn('查看改动 sample.pdf')).to_be_visible()
        btn('关闭 Git 同步').tap()
        btn('新建文件').first.tap()
        page.get_by_placeholder('例如 README.md 或 main.py').fill('main.py')
        btn('创建文件').tap()
        expect(page.locator('.current-doc')).to_contain_text('main.py')
        editor.focus()
        page.keyboard.insert_text('print("Hello, 云笺")')
        expect(page.locator('.current-doc .dot-mark')).to_be_visible()
        btn('返回我的仓库').first.tap()
        btn('暂存草稿').tap()
        btn('打开 随手记').wait_for()
        page.reload()
        btn('打开 随手记').tap()
        expect(editor).to_contain_text('Hello, 云笺')
        btn('保存').tap()
        expect(page.locator('.current-doc .dot-mark')).to_have_count(0)
        back()
        btn('添加仓库').tap()
        btn('本地新建').tap()
        page.get_by_placeholder('例如  读书笔记').fill('读书笔记')
        btn('创建并打开').tap()
        expect(page.locator('.current-doc')).to_contain_text('README.md')
        back()
        btn('打开 读书笔记').wait_for()
        btn('添加仓库').tap()
        page.get_by_placeholder('owner/repository 或 GitHub HTTPS 地址').fill('https://github.com/demo/journal.git')
        btn('检查仓库').tap()
        btn('克隆并打开').tap()
        btn('收起窗口').tap()
        btn('版本与更新').tap()
        expect(btn('立即更新')).to_be_disabled()
        back()
        page.reload()
        btn('查看进度').tap()
        shot('cancel-download')
        btn('取消下载').tap()
        expect(page.get_by_text('已取消下载，本次临时文件已清理')).to_be_visible()
        expect(btn('打开 demo/journal')).to_have_count(0)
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
        back()
        btn('打开 读书笔记').wait_for()
        btn('深色模式').tap()
        shot('dark')
        for width,height in [(800,1280),(640,760),(412,866),(360,716),(1280,800)]:
            page.set_viewport_size({'width':width,'height':height})
            assert page.locator('.home').evaluate('e=>e.scrollWidth<=e.clientWidth+1')
            assert page.locator('.repo-item').first.evaluate("""row => {
              for (const selector of ['.row-action', '.remove-action']){
                const box=row.querySelector(selector).getBoundingClientRect()
                const button=document.elementFromPoint(box.x+box.width/2,box.y+box.height/2)?.closest('button')
                if(!button?.matches(selector==='.row-action'?'.repo-main':'.remove-action'))return false
              }
              return true
            }"""), 'open and remove must have separate hit areas at ' + str(width)
            if width==800: shot('portrait')
        btn('从本机删除 读书笔记').tap()
        expect(page.locator('.removal-size')).to_be_visible()
        expect(btn('从本机删除')).to_be_disabled()
        expect(page.get_by_text('这是纯本地仓库。删除后无法从 GitHub 恢复。')).to_be_visible()
        btn('取消').tap()
        btn('打开 读书笔记').wait_for()
        btn('打开 demo/journal').tap()
        btn('分栏').tap()
        editor.focus()
        page.keyboard.press('Control+End')
        page.keyboard.insert_text('不要恢复此草稿')
        btn('返回我的仓库').first.tap()
        btn('暂存草稿').tap()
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
        expect(btn('打开 demo/journal')).to_have_count(0)
        expect(btn('打开 读书笔记')).to_be_visible()
        expect(btn('打开 随手记')).to_be_visible()
        assert page.evaluate("""id=>Object.keys(localStorage).every(k=>!k.includes(id)) &&
          !localStorage.getItem('yj:recent-project') && localStorage.getItem('draft:other:README.md')==='unrelated'""",repo_id)
        btn('添加仓库').tap()
        page.get_by_placeholder('owner/repository 或 GitHub HTTPS 地址').fill('demo/journal')
        btn('检查仓库').tap()
        btn('克隆并打开').tap()
        btn('分栏').tap(timeout=20000)
        expect(editor).to_contain_text('另一台设备的更新',timeout=20000)
        expect(editor).not_to_contain_text('不要恢复此草稿')
        back()
        btn('版本与更新').tap()
        expect(page.get_by_text('已是最新版本')).to_be_visible()
        expect(btn('立即更新')).to_have_count(0)
        btn('检查更新').tap()
        expect(page.get_by_role('alert')).to_contain_text('暂时无法检查更新')
        expect(btn('立即更新')).to_have_count(0)
        btn('检查更新').tap()
        expect(btn('立即更新')).to_be_enabled()
        page.locator('.hub-dialog .dialog-actions').get_by_text('关闭',exact=True).tap()
        assert page.evaluate('window.lastUpdate===undefined')
        assert not errors, errors
        print('PASS:', (str(options.apk) if package else 'dist'), 'Word DOCX, DOC, image, search, outline, export fallback, in-app update, retry, current version, cancel and restart clone, delete and reclone, isolated draft cleanup, PDF, offline edit, history, diff, selective commit, draft recovery, new project, clone, push and pull from a second checkout, 5 viewport sizes')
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
