"""Build a searchable HTML index for the website and for offline browsing."""
from pack_english import ROOT, ASSETS, decks
import json
import html

cards={}
courses=[]
total=0
for course,rows in decks():
    record={k:course[k] for k in ('id','group','title','hint')}
    record['rows']=[]
    for row in rows:
        key=tuple(row.get(k,'') for k in ('term','meaning','pos','ipa','example','translation',
                                          'cue','cueZh','forms','collocation','gloss'))
        record['rows'].append(cards.setdefault(key,len(cards)))
    total+=len(rows)
    courses.append(record)
s="""<!doctype html><html lang=zh-CN><meta charset=utf-8><meta name=viewport content="width=device-width, initial-scale=1">
<title>先学一下 · 英语词库一览</title><style>
*{box-sizing:border-box}body{margin:0 auto;max-width:1070px;background:#f6f7f2;color:#19332c;font:15px/1.55 system-ui,sans-serif;padding:20px}
header,.row,nav,.bar{display:flex;align-items:center;gap:12px}header{font-weight:750;font-size:20px;padding-bottom:18px}svg{width:43px}a{color:#00654f}header a{margin-left:auto;font-size:14px}
.banner{padding:23px 26px;background:#ffde79;border-radius:23px}h1{font-size:clamp(23px,4vw,33px);letter-spacing:-1px;margin:0 0 5px}p{margin:0}nav{flex-wrap:wrap;gap:6px;margin:18px 0 12px}
button,select,input{cursor:pointer;font:inherit;color:inherit;background:white;border:1px solid #d5e0d9;border-radius:18px;padding:8px 15px;min-width:0}
[aria-pressed=true]{background:#007759;color:white;border-color:#007759;font-weight:650}
.bar{flex-wrap:wrap;gap:8px}input{flex:2 1 250px;cursor:text}select{flex:1 1 216px}.bar button{color:#00664d}.status{color:#436258;padding:13px 4px}
main{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:14px}
article{background:white;border:1px solid #e1e8e2;border-radius:20px;padding:18px;overflow-wrap:anywhere}
small{font-size:12px;color:#00684e;background:#e0f5ea;border-radius:12px;padding:3px 10px;display:inline-block}
h2{font-size:23px;line-height:1.25;margin:12px 0 6px}b{color:#007659}em{color:#687870;font-style:normal;font-size:15px}
.combo{margin-top:9px}blockquote{margin:13px 0 0;background:#fff7df;padding:13px;border-radius:13px;font-size:16px}blockquote div{font-size:14px;color:#5b614d}
.cue{padding-bottom:8px;border-bottom:1px dashed #dfd3ad;margin-bottom:8px}footer{margin:20px 0;color:#5e756c;font-size:13px}pre{white-space:pre-wrap}#more{display:block;margin:16px auto;background:#007759;color:white;padding:10px 30px}#more[hidden]{display:none}
@media(max-width:690px){main{grid-template-columns:1fr}body{padding:14px}button{font-size:14px;padding:7px 11px}.banner{padding:18px}.bar input{flex-basis:100%}}
</style><header>ICON 先学一下 <a href="https://andy7076.github.io/StepLearn/">项目主页 ↗</a></header>
<div class=banner><h1>25 个词包 · TOTAL 条学习内容</h1><p>跨包去重后共 DISTINCT 个单词和短语。在应用的「学习规则 → 英语词库」按需下载，每次学几个由你设置。</p></div>
<nav aria-label="按学习阶段筛选"></nav><div class=bar><input aria-label="搜索" placeholder="搜索单词、短语、释义或例句" type=search><select aria-label="选择词包"></select><button id=clear>重置</button></div>
<div class=status role=status></div><main></main><button id=more>继续查看</button>
<footer>年级为建议难度。考试词包按开源词典的考试标签整理，用于备考练习。美式发音请在应用中播放。<details><summary>词库来源与许可</summary><a href="https://github.com/andy7076/StepLearn/tree/main/vocabulary">词表与分级说明</a>　英语词汇参考 ECDICT，音标参考 CMUdict。<pre>LICENSES</pre></details></footer>
<script>
const [cards,packs]=DATA;
for(const p of packs){p.rows=p.rows.map(index=>cards[index]);p.count=p.rows.length}
const $=q=>document.querySelector(q), main=$('main'), q=$('input'), select=$('select'), statusLine=$('.status'), more=$('#more');
let group='全部',items=[],pos=0;
function el(parent,tag,text){let v=document.createElement(tag);v.textContent=text;parent.append(v);return v}
const groups=['全部',...new Set(packs.map(p=>p.group))];
function display(n){
 let section=n==='全部'?packs:packs.filter(p=>p.group===n);
 group=n;
 document.querySelectorAll('nav button').forEach(b=>b.setAttribute('aria-pressed',b.textContent===n));
 select.replaceChildren(new Option('全部词包（'+section.length+'）',''));
 for(let p of section)select.add(new Option(p.title+' · '+p.count+' 条',p.id));
 refresh();
}
function refresh(){
 let key=q.value.toLowerCase().trim();
 let active=packs.filter(p=>(group==='全部'||p.group===group)&&(!select.value||p.id===select.value));
 items=active.flatMap(p=>p.rows.filter(r=>!key||r.join(' ').toLowerCase().includes(key)).map(r=>[p,r]));
 let focus=active.length===1?active[0]:null;
 let hint=focus?focus.hint+' · ':'';
 statusLine.textContent=hint+(items.length?'找到 '+items.length.toLocaleString('zh-CN')+' 条':'未找到匹配内容，请换个词或点重置。');
 main.replaceChildren();pos=0;next();
}
function next(){
 for(let end=Math.min(pos+20,items.length);pos<end;pos++){
 let [p,[word,zh,part,ipa,sentence,tr,ask,reply,forms,combo,gloss]]=items[pos],card=el(main,'article','');
 el(card,'small',p.group+' · '+p.title);
 el(card,'h2',word);el(card,'em','/'+ipa+'/　');el(card,'b',part+' '+zh);
 if(combo)el(card,'p',combo+' · '+gloss).className='combo';
 if(forms)el(card,'blockquote',forms);
 if(!sentence)continue;
 let quote=el(card,'blockquote','');
 if(ask){el(quote,'span',ask);el(quote,'div',reply).className='cue'}
 el(quote,'span',sentence);el(quote,'div',tr);
 }
 more.hidden=pos>=items.length;more.textContent='再看 '+Math.min(20,items.length-pos)+' 条';
}
groups.forEach(g=>el($('nav'),'button',g).onclick=()=>display(g));
q.oninput=select.onchange=refresh;$('#clear').onclick=()=>{q.value='';display('全部')};more.onclick=next;display('全部');
</script></html>"""
data=json.dumps((list(cards),courses),ensure_ascii=False,separators=(',',':')).replace('<',r'\u003c')
licenses='\n'.join(p.read_text() for p in sorted(ASSETS.glob('*LICENSE*')))
s=s.replace('ICON ',(ROOT/'docs/assets/icon.svg').read_text()).replace('LICENSES',html.escape(licenses))
distinct=len({key[0].casefold() for key in cards})
s=s.replace('TOTAL',f'{total:,}').replace('DISTINCT',f'{distinct:,}').replace('=DATA;', '='+data+';')
(ROOT/'docs/words.html').write_text(s+'\n',encoding='utf-8')
print(f'Indexed {total} learning cards from {len(courses)} courses')
