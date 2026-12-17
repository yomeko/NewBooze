#!/bin/bash
# Macでの読み取り専用チェック。接続先ID、認証情報、ユーザー情報は出力しない。
set -eu
umask 077
cd "$(dirname "$0")/.."
mkdir -p build
export PATH="$HOME/.local/bin:/opt/homebrew/opt/mariadb@10.11/bin:/opt/homebrew/bin:$PATH"
export AWS_PAGER="" AWS_MAX_ATTEMPTS=2
python3 - <<'PY' | tee build/release-check.txt
import json, os, subprocess as sp
from pathlib import Path
from datetime import datetime, timezone

def read(*cmd):
    r=sp.run(cmd,capture_output=True,text=True,timeout=30,check=True)
    return r.stdout.strip()

def aws(*args):
    return json.loads(read('aws','--profile','newbooze','--region','ap-southeast-2','--output','json',*args))

print(datetime.now(timezone.utc).isoformat())
try:
    region=read('aws','configure','get','region','--profile','newbooze')
    if region!='ap-southeast-2': raise ValueError()
    project=aws('sts','get-caller-identity')['Account']
    plan=aws('freetier','get-account-plan-state')
    if plan.get('accountId')!=project: raise ValueError()
    credit=plan.get('accountPlanRemainingCredits') or {}
    print('Sydney',plan['accountPlanType'],plan['accountPlanStatus'],credit.get('amount'),credit.get('unit'),plan.get('accountPlanExpirationDate'))
    for action,key in [('get-instances','instances'),('get-instance-snapshots','instanceSnapshots')]:
        result=aws('lightsail',action)[key]
        print(key,[(item['name'],item['state'],item.get('createdAt')) for item in result if 'newbooze' in item['name'].lower()])
except Exception:
    print('AWSの確認ができません。AWS Settings と newbooze のログイン状態を確認してください。')
try:
    cfg={}
    for line in Path('src/main/resources/application.properties').read_text().splitlines():
        if line.startswith(('spring.datasource.username=', 'spring.datasource.password=')):
            k,v=line.split('=',1)
            if v.startswith('${'):
                key,_,default=v[2:-1].partition(':')
                v=os.environ.get(key,default)
            cfg[k.split('.')[-1]]=v
    os.environ['MYSQL_PWD']=cfg['password']
    base=['mariadb' ,'--no-defaults','--protocol=tcp','-h127.0.0.1','-P3306','-u'+cfg['username'],'-NB','issho_no_deai','-e']
    print('DB / バージョン / 銘柄数',read(*base,'SELECT DATABASE(),VERSION(),COUNT(*) FROM sake'))
    table=read(*base,"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='pairing_items'")
    print('pairing_items',read(*base,'SELECT COUNT(*) FROM pairing_items')+' 件' if table=='1' else 'なし')
except Exception:
    print('ローカルDBに接続できません。')
PY
