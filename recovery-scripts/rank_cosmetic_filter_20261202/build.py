from pathlib import Path
import zipfile,yaml,subprocess,json,hashlib
r=Path('rank_cosmetic_filter_20261202');java=Path('C:/Program Files/Java/jdk-25.0.2/bin')
original=Path('premium_all_22_20261202/build.py').read_text()
start=original.index("cp=';'.join");end=original.index('\nimport shutil',start)
scope={'Path':Path};exec(original[start:end],scope);cp=str((r/'before-BMSRankUtilities.jar').resolve())+';'+scope['cp']
classes=r/'classes';classes.mkdir(exist_ok=True)
args=['-encoding','UTF-8','-cp',cp,'-d',str(classes.resolve()),str((r/'RankCosmetics.java').resolve()),str((r/'RankRewardCatalog.java').resolve())]
(r/'compile.args').write_text('\n'.join('"'+x.replace('\\','/')+'"' for x in args))
subprocess.run([str(java/'javac.exe'),'@'+str(r/'compile.args')],check=True)
asm=';'.join(str(p.resolve()) for p in [Path('fishing_minigame_20261126/test-server/plugins/CustomFishing/libs/org/ow2/asm/asm/9.10.1/asm-9.10.1.jar'),Path('test_server/libraries/org/ow2/asm/asm-tree/9.9.1/asm-tree-9.9.1.jar')])
subprocess.run([str(java/'javac.exe'),'-cp',asm,'-d',str((r/'patcher').resolve()),str(r/'PatchRankPlatform.java')],check=True)
with zipfile.ZipFile(r/'before-BMSRankUtilities.jar') as z:
 path='bms/rankutilities/RankPlatform.class';(r/'RankPlatform-before.class').write_bytes(z.read(path))
subprocess.run([str(java/'java.exe'),'-cp',str((r/'patcher').resolve())+';'+asm,'PatchRankPlatform',str(r/'RankPlatform-before.class'),str(r/'RankPlatform-after.class')],check=True)
with zipfile.ZipFile(r/'before-BMSRankUtilities.jar') as old,zipfile.ZipFile(r/'BMSRankUtilities-1.7.8-rank-cosmetics.jar','w',zipfile.ZIP_DEFLATED) as new:
 replacements={p.relative_to(classes).as_posix():p.read_bytes() for p in classes.rglob('*.class')}
 replacements['bms/rankutilities/RankPlatform.class']=(r/'RankPlatform-after.class').read_bytes()
 plugin=yaml.safe_load(old.read('plugin.yml'));plugin['version']='1.7.8-rank-cosmetics';replacements['plugin.yml']=yaml.safe_dump(plugin,sort_keys=False).encode()
 for info in old.infolist():new.writestr(info,replacements.pop(info.filename,old.read(info)))
 for key,value in replacements.items():new.writestr(key,value)
with zipfile.ZipFile(r/'before-BMSRankUtilities.jar') as old,zipfile.ZipFile(r/'BMSRankUtilities-1.7.8-rank-cosmetics.jar') as new:
 changed=[n for n in old.namelist() if old.read(n)!=new.read(n)]
 assert all(n=='plugin.yml' or n.startswith('bms/rankutilities/RankCosmetics') or n=='bms/rankutilities/RankPlatform.class' for n in changed),changed
 print('Preserved all unrelated installed classes. Changed:',changed)
(r/'classpath.txt').write_text(str((r/'BMSRankUtilities-1.7.8-rank-cosmetics.jar').resolve())+';'+scope['cp'])
cfg=yaml.safe_load((r/'before-platform.yml').read_bytes());cfg['rank-cosmetics']['price-limit-shards']=400;cfg['rank-cosmetics']['include-shop-cosmetics']=True
if (r/'native-catalog.json').exists():cfg['cosmetics'].update(__import__('json').loads((r/'native-catalog.json').read_text(encoding='utf-8')))
comment='# Rank cosmetic rewards: ALL shows all eligible cosmetics, or set a STRICT upper Shard price.\n# 400 means prices below 400 only; an item costing exactly 400 is excluded.\n# include-shop-cosmetics adds registered HMC cosmetics that are sold in PixelProfiler.\n# Run /bmsrankutilities reload after changing the limit or cosmetic shop prices.\n# Price restrictions apply to new selections/replacements, preserving prior valid selections.\n'
(r/'after-platform.yml').write_text(comment+yaml.safe_dump(cfg,sort_keys=False,allow_unicode=True,width=140),encoding='utf-8')
assert {k:v for k,v in cfg.items() if k not in ('rank-cosmetics','cosmetics')}=={k:v for k,v in yaml.safe_load((r/'before-platform.yml').read_bytes()).items() if k not in ('rank-cosmetics','cosmetics')}
print('Built 1.7.8-rank-cosmetics; strict limit 400; includes current shop cosmetics.')
