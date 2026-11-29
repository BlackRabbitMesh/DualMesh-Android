"""Published and deployment-local radio presets."""
import json
import math
from pathlib import Path
import uuid

from flask import jsonify, request

from monitoring import admin_token, authorize, parse_command

SCHEMA = """
CREATE TABLE IF NOT EXISTS custom_presets(id TEXT PRIMARY KEY,payload TEXT);
CREATE TABLE IF NOT EXISTS preset_favorites(id TEXT PRIMARY KEY);
"""
BUILTINS=tuple(json.loads(Path(__file__).with_name("radio-presets.json").read_text()))


def validate(preset):
    if not isinstance(preset,dict):
        raise ValueError("Expected a preset object")
    name=preset.get("name")
    if not isinstance(name,str) or not name.strip() or len(name)>80:
        raise ValueError("Name must contain 1–80 characters")
    freq,bw,sf,cr=(preset.get(key) for key in ("freq","bw","sf","cr"))
    if (type(freq) not in (int,float) or not math.isfinite(freq) or not 150<=freq<=960
            or type(bw) not in (int,float) or bw not in (62.5,125,250,500)
            or type(sf) is not int or not 5<=sf<=12 or type(cr) is not int or not 5<=cr<=8):
        raise ValueError("Unsupported LoRa values")
    return dict(name=name.strip(),freq=freq,bw=bw,sf=sf,cr=cr)


def install(app,connect):
    @app.get("/api/presets")
    def get_presets():
        with connect() as db:
            values=list(BUILTINS)+[{**json.loads(row["payload"]),"id":row["id"],"custom":True}
                                   for row in db.execute("SELECT * FROM custom_presets ORDER BY id")]
            favorites={row[0] for row in db.execute("SELECT id FROM preset_favorites")}
        result=[]
        for value in values:
            try:
                parse_command(dict(value,action="radio",confirm=True))
                applicable=True
            except ValueError:
                applicable=False
            result.append(dict(value,favorite=value["id"] in favorites,applicable=applicable))
        return jsonify(presets=result,schema_version=1)

    @app.post("/api/presets")
    def edit_presets():
        if not authorize(admin_token()):
            return jsonify(error="Valid Pi radio admin token required"),403
        body=request.get_json(silent=True)
        if not isinstance(body,dict):
            return jsonify(error="Invalid request"),400
        action,key=body.get("action"),body.get("id","")
        if not isinstance(key,str) or len(key)>80:
            return jsonify(error="Invalid preset identifier"),400
        try:
            with connect() as db:
                current=db.execute("SELECT payload FROM custom_presets WHERE id=?",(key,)).fetchone()
                if action=="delete":
                    if not current:
                        return jsonify(error="Only custom presets can be deleted"),404
                    db.execute("DELETE FROM custom_presets WHERE id=?",(key,))
                    db.execute("DELETE FROM preset_favorites WHERE id=?",(key,))
                elif action=="favorite":
                    if not current and not any(v["id"]==key for v in BUILTINS):
                        return jsonify(error="Unknown preset"),404
                    if body.get("enabled") is True:
                        db.execute("INSERT OR IGNORE INTO preset_favorites VALUES(?)",(key,))
                    else:
                        db.execute("DELETE FROM preset_favorites WHERE id=?",(key,))
                elif action=="import":
                    values=body.get("presets")
                    if not isinstance(values,list) or len(values)>500:
                        raise ValueError("Import up to 500 preset objects per request")
                    validated=[validate(v) for v in values]
                    db.executemany("INSERT INTO custom_presets VALUES(?,?)",
                                   [(uuid.uuid4().hex,json.dumps(v)) for v in validated])
                elif action=="save":
                    values=validate(body.get("preset"))
                    if key and not current:
                        return jsonify(error="Only custom presets can be edited"),404
                    key=key or uuid.uuid4().hex
                    db.execute("INSERT OR REPLACE INTO custom_presets VALUES(?,?)",(key,json.dumps(values)))
                else:
                    raise ValueError("Unsupported preset action")
        except ValueError as error:
            return jsonify(error=str(error)),400
        return jsonify(ok=True,id=key)
