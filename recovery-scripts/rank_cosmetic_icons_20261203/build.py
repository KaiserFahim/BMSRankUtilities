from pathlib import Path
import subprocess,zipfile,yaml
r=Path('rank_cosmetic_icons_20261203');j=Path('C:/Program Files/Java/jdk-25.0.2/bin');base=Path('rank_cosmetic_filter_20261202')
cp=str((r/'before.jar').resolve())+';'+(base/'classpath.txt').read_text()
asm=';'.join(str(p.resolve()) for p in [Path('fishing_minigame_20261126/test-server/plugins/CustomFishing/libs/org/ow2/asm/asm/9.10.1/asm-9.10.1.jar'),Path('test_server/libraries/org/ow2/asm/asm-tree/9.9.1/asm-tree-9.9.1.jar')])
subprocess.run([str(j/'javac.exe'),'-encoding','UTF-8','-cp',cp,'-d',str(r/'classes'),str(r/'RankCosmeticIcons.java')],check=True)
subprocess.run([str(j/'javac.exe'),'-cp',asm,'-d',str(r/'patcher'),str(r/'PatchIcons.java')],check=True)
with zipfile.ZipFile(r/'before.jar') as z:(r/'RankPlatform-before.class').write_bytes(z.read('bms/rankutilities/RankPlatform.class'))
subprocess.run([str(j/'java.exe'),'-cp',str(r/'patcher')+';'+asm,'PatchIcons',str(r/'RankPlatform-before.class'),str(r/'RankPlatform-after.class')],check=True)
with zipfile.ZipFile(r/'before.jar') as old,zipfile.ZipFile(r/'BMSRankUtilities-1.7.9-cosmetic-icons.jar','w',zipfile.ZIP_DEFLATED) as out:
 for info in old.infolist():
  data=old.read(info)
  if info.filename=='bms/rankutilities/RankPlatform.class':data=(r/'RankPlatform-after.class').read_bytes()
  if info.filename=='plugin.yml':
   plugin=yaml.safe_load(data);plugin['version']='1.7.9-cosmetic-icons';data=yaml.safe_dump(plugin,sort_keys=False).encode()
  out.writestr(info,data)
 out.writestr('bms/rankutilities/RankCosmeticIcons.class',(r/'classes/bms/rankutilities/RankCosmeticIcons.class').read_bytes())
with zipfile.ZipFile(r/'before.jar') as a,zipfile.ZipFile(r/'BMSRankUtilities-1.7.9-cosmetic-icons.jar') as b:
 changed=[n for n in a.namelist() if a.read(n)!=b.read(n)];assert changed==['plugin.yml','bms/rankutilities/RankPlatform.class'] or set(changed)=={'plugin.yml','bms/rankutilities/RankPlatform.class'},changed
 print('Preserved all other installed classes.')
testcp=str((r/'BMSRankUtilities-1.7.9-cosmetic-icons.jar').resolve())+';'+str((base/'testclasses').resolve())+';'+cp
subprocess.run([str(j/'java.exe'),'-Xverify:all','-cp',testcp,'bms.rankutilities.VerifyRewardPatch'],check=True,stdout=(r/'verify.log').open('w'),stderr=subprocess.STDOUT)
print((r/'verify.log').read_text())
