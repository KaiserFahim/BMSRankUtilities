from pathlib import Path
import subprocess,zipfile,yaml
r=Path('rank_choice_layout_20261203');j=Path('C:/Program Files/Java/jdk-25.0.2/bin');base=Path('rank_cosmetic_filter_20261202')
cp=str((r/'before.jar').resolve())+';'+(base/'classpath.txt').read_text()
subprocess.run([str(j/'javac.exe'),'-encoding','UTF-8','-cp',cp,'-d',str(r/'classes'),str(r/'RankBattlePassHub.java')],check=True)
with zipfile.ZipFile(r/'before.jar') as old,zipfile.ZipFile(r/'BMSRankUtilities-1.7.11-choice-layout.jar','w',zipfile.ZIP_DEFLATED) as out:
 for info in old.infolist():
  data=old.read(info)
  if info.filename=='bms/rankutilities/RankBattlePassHub.class':data=(r/'classes/bms/rankutilities/RankBattlePassHub.class').read_bytes()
  if info.filename=='plugin.yml':
   p=yaml.safe_load(data);p['version']='1.7.11-choice-layout';data=yaml.safe_dump(p,sort_keys=False).encode()
  out.writestr(info,data)
with zipfile.ZipFile(r/'before.jar') as a,zipfile.ZipFile(r/'BMSRankUtilities-1.7.11-choice-layout.jar') as b:
 changed=[n for n in a.namelist() if a.read(n)!=b.read(n)];assert set(changed)=={'plugin.yml','bms/rankutilities/RankBattlePassHub.class'},changed
 print('Only menu hub and version changed. All rank and Battle Pass reward logic retained.')
testcp=str((r/'BMSRankUtilities-1.7.11-choice-layout.jar').resolve())+';'+str((base/'testclasses').resolve())+';'+cp
subprocess.run([str(j/'java.exe'),'-Xverify:all','-cp',testcp,'bms.rankutilities.VerifyRewardPatch'],check=True)
