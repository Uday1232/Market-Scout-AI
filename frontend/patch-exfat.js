const fs = require('fs');
const path = require('path');
const { PassThrough } = require('stream');

function patchError(err) {
  if (err && (err.code === 'EISDIR' || err.code === 'UNKNOWN')) {
    err.code = 'EINVAL';
  }
  return err;
}

// 1. readlink patches
const origReadlinkSync = fs.readlinkSync;
fs.readlinkSync = function (...args) {
  try {
    return origReadlinkSync.apply(this, args);
  } catch (err) {
    throw patchError(err);
  }
};

const origReadlink = fs.readlink;
fs.readlink = function (...args) {
  const cb = args[args.length - 1];
  if (typeof cb === 'function') {
    args[args.length - 1] = function (err, linkString) {
      return cb(patchError(err), linkString);
    };
  }
  return origReadlink.apply(this, args);
};

if (fs.promises && fs.promises.readlink) {
  const origPromisesReadlink = fs.promises.readlink;
  fs.promises.readlink = async function (...args) {
    try {
      return await origPromisesReadlink.apply(this, args);
    } catch (err) {
      throw patchError(err);
    }
  };
}

// 2. realpath patches for Windows exFAT
const origRealpathSync = fs.realpathSync;
function safeRealpathSync(p, options) {
  try {
    return origRealpathSync(p, options);
  } catch (err) {
    if (err && (err.code === 'UNKNOWN' || err.code === 'EINVAL' || err.code === 'EISDIR')) {
      return path.resolve(p);
    }
    throw patchError(err);
  }
}
fs.realpathSync = safeRealpathSync;
if (origRealpathSync && origRealpathSync.native) {
  fs.realpathSync.native = function (p, options) {
    try {
      return origRealpathSync.native(p, options);
    } catch (err) {
      if (err && (err.code === 'UNKNOWN' || err.code === 'EINVAL' || err.code === 'EISDIR')) {
        return path.resolve(p);
      }
      throw patchError(err);
    }
  };
}

// 3. Intercept .next/trace write stream to prevent Windows exFAT EPERM crash
const origCreateWriteStream = fs.createWriteStream;
fs.createWriteStream = function (filePath, options) {
  if (filePath && /[\\/]trace$/.test(String(filePath))) {
    const pt = new PassThrough();
    pt.close = (cb) => { if (cb) cb(); };
    return pt;
  }
  return origCreateWriteStream.apply(this, arguments);
};

// 4. Ensure destination directories exist during rename on exFAT
const origRename = fs.rename;
fs.rename = function (oldPath, newPath, callback) {
  try {
    fs.mkdirSync(path.dirname(newPath), { recursive: true });
  } catch (e) {}
  return origRename.call(this, oldPath, newPath, (err) => {
    if (err && err.code === 'ENOENT' && !fs.existsSync(oldPath)) {
      return callback(null);
    }
    callback(err);
  });
};

const origRenameSync = fs.renameSync;
fs.renameSync = function (oldPath, newPath) {
  try {
    fs.mkdirSync(path.dirname(newPath), { recursive: true });
  } catch (e) {}
  try {
    return origRenameSync.call(this, oldPath, newPath);
  } catch (err) {
    if (err && err.code === 'ENOENT' && !fs.existsSync(oldPath)) {
      return;
    }
    throw err;
  }
};

if (fs.promises && fs.promises.rename) {
  const origPromisesRename = fs.promises.rename;
  fs.promises.rename = async function (oldPath, newPath) {
    try {
      await fs.promises.mkdir(path.dirname(newPath), { recursive: true });
    } catch (e) {}
    try {
      return await origPromisesRename.call(this, oldPath, newPath);
    } catch (err) {
      if (err && err.code === 'ENOENT' && !fs.existsSync(oldPath)) {
        return;
      }
      throw err;
    }
  };
}

// 5. Ensure edge-runtime-webpack.js exists when NFT traces it
function ensureEdgeWebpack(p) {
  if (p && String(p).endsWith('edge-runtime-webpack.js') && !fs.existsSync(p)) {
    try {
      fs.mkdirSync(path.dirname(p), { recursive: true });
      fs.writeFileSync(p, '');
    } catch (e) {}
  }
}

const origOpen = fs.open;
fs.open = function (p, flags, mode, callback) {
  if (typeof mode === 'function') {
    callback = mode;
    mode = undefined;
  }
  ensureEdgeWebpack(p);
  return origOpen.call(this, p, flags, mode, callback);
};

const origReadFileSync = fs.readFileSync;
fs.readFileSync = function (p, options) {
  ensureEdgeWebpack(p);
  return origReadFileSync.call(this, p, options);
};

if (fs.promises && fs.promises.open) {
  const origPromisesOpen = fs.promises.open;
  fs.promises.open = async function (p, flags, mode) {
    ensureEdgeWebpack(p);
    return await origPromisesOpen.call(this, p, flags, mode);
  };
}

if (fs.promises && fs.promises.readFile) {
  const origPromisesReadFile = fs.promises.readFile;
  fs.promises.readFile = async function (p, options) {
    ensureEdgeWebpack(p);
    return await origPromisesReadFile.call(this, p, options);
  };
}
