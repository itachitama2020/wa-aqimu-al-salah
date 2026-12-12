// Personal Apps Script. Only the editor can set the AWQAT_AUTH script property.
function verifyDrive() {
  const props = PropertiesService.getScriptProperties();
  const sample = {revision:Utilities.getUuid(), savedAt:Date.now(), size:2, data:"A".repeat(40)};
  const id = store_(props.getProperty("TEST_FILE"), sample, "Awqat-test.json");
  props.setProperty("TEST_FILE", id);
  if (load_(id).revision !== sample.revision) throw Error("Drive readback failed");
  console.log("Drive write and read verified");
}
function store_(id, record, name) {
  const blob = Utilities.newBlob(JSON.stringify(record), "application/octet-stream", name);
  if (id) return Drive.Files.update({}, id, blob, {fields:"id"}).id;
  return Drive.Files.create({name:name}, blob, {fields:"id"}).id;
}
function load_(id) {
  const result = Drive.Files.get(id, {alt:"media"});
  const value = typeof result === "string" ? result : result.getDataAsString ? result.getDataAsString("UTF-8") : JSON.stringify(result);
  const r = JSON.parse(value);
  if (!valid_(r)) throw Error("Invalid file");
  return r;
}
function valid_(r) {
  return r && /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(r.revision)
    && Number.isSafeInteger(r.savedAt) && r.savedAt > 0
    && Number.isInteger(r.size) && r.size > 0 && r.size <= 4194304
    && typeof r.data === "string" && r.data.length === 4*Math.ceil((r.size+28)/3)
    && !/[^A-Za-z0-9+/=]/.test(r.data);
}
function sign_(message, secret) {
  const key = secret.match(/../g).map(x => (parseInt(x,16)+128)%256-128);
  return Utilities.computeHmacSha256Signature(Utilities.newBlob(message).getBytes(),key);
}
function authorized_(req, secret) {
  if (!secret || !/^[0-9a-f]{64}$/.test(secret) || typeof req.body !== "string"
    || typeof req.mac !== "string" || !/^[0-9a-f]{64}$/.test(req.mac)) return false;
  const digest = sign_(req.body,secret);
  let bad = 0;
  for(let i=0;i<32;i++) bad |= (digest[i]&255)^parseInt(req.mac.slice(2*i,2*i+2),16);
  return bad === 0;
}
function process_(e) {
  const deny = {ok:false,error:"auth"};
  if (!e || !e.postData || e.postData.contents.length > 12000000) return deny;
  const props = PropertiesService.getScriptProperties();
  const req = JSON.parse(e.postData.contents);
  const secret = props.getProperty("AWQAT_AUTH");
  if (!authorized_(req,secret)) return deny;
  const p = JSON.parse(req.body);
  if (!Number.isSafeInteger(p.ts) || Math.abs(Date.now()-p.ts)>300000 ||
     !/^[0-9a-f]{32}$/.test(p.nonce) || !["get","set"].includes(p.op)) return deny;
  const lock = LockService.getScriptLock();
  lock.waitLock(15000);
  try {
    const now = Date.now();
    const recent = JSON.parse(props.getProperty("REQUESTS") || "[]").filter(a=>a[1]>=now);
    if (recent.length>=120 || recent.some(a=>a[0]===p.nonce)) return deny;
    recent.push([p.nonce,p.ts+300000]);
    props.setProperty("REQUESTS", JSON.stringify(recent));
    let id = props.getProperty("FILE_ID");
    let record = id ? load_(id) : null;
    if (p.op === "set") {
      if (!valid_(p.record)) return {ok:false,error:"limit"};
      if (p.expected !== (record ? record.revision : "") || p.record.revision === p.expected)
        return {ok:false,error:"conflict"};
      id = store_(id,p.record,"Wa-Aqimu-Al-Salah.encrypted");
      props.setProperty("FILE_ID",id);
      record = load_(id);
      if (record.revision !== p.record.revision || record.data !== p.record.data) throw Error("Mismatch");
    }
    const responseTag = sign_("reply/"+p.nonce+"/"+(record ? record.revision : ""),secret)
      .map(x=>(x&255).toString(16).padStart(2,"0")).join("");
    return {ok:true,nonce:p.nonce,record:record,responseTag:responseTag};
  } finally {lock.releaseLock();}
}
function doPost(e) {
  let result;
  try {result=process_(e);} catch(error) {result={ok:false,error:"failed"};}
  return ContentService.createTextOutput(JSON.stringify(result)).setMimeType(ContentService.MimeType.JSON);
}
