use std::fs::File;
use std::io::{Error, ErrorKind};

use crate::sys::RawFd;

/// Finds the next data offset at or after `offset`.
/// Returns `Ok(Some(pos))` if data found.
/// Returns `Ok(None)` if no more data (only holes until EOF, i.e. ENXIO).
/// Returns `Err(Unsupported)` if the filesystem doesn't support sparse extents (EINVAL/ENOTSUP).
pub fn seek_data(fd: RawFd, offset: i64) -> Result<Option<i64>, Error> {
    #[cfg(unix)]
    {
        let pos: i64 = unsafe {
            #[cfg(any(target_os = "linux", target_os = "android"))]
            {
                libc::lseek64(fd, offset, libc::SEEK_DATA)
            }
            #[cfg(not(any(target_os = "linux", target_os = "android")))]
            {
                libc::lseek(fd, offset, libc::SEEK_DATA)
            }
        };
        if pos >= 0 {
            return Ok(Some(pos));
        }
        let err = Error::last_os_error();
        if let Some(code) = err.raw_os_error() {
            if code == libc::ENXIO {
                return Ok(None);
            }
            if code == libc::EINVAL || code == libc::ENOTSUP || code == libc::EOPNOTSUPP {
                return Err(Error::from(ErrorKind::Unsupported));
            }
        }
        Err(err)
    }
    #[cfg(windows)]
    {
        let _ = (fd, offset);
        Err(Error::from(ErrorKind::Unsupported))
    }
}

/// Finds the next hole offset at or after `offset`.
/// Returns `Ok(Some(pos))` if hole found.
/// Returns `Ok(None)` if no more hole (ENXIO).
/// Returns `Err(Unsupported)` if the filesystem doesn't support sparse extents.
pub fn seek_hole(fd: RawFd, offset: i64) -> Result<Option<i64>, Error> {
    #[cfg(unix)]
    {
        let pos: i64 = unsafe {
            #[cfg(any(target_os = "linux", target_os = "android"))]
            {
                libc::lseek64(fd, offset, libc::SEEK_HOLE)
            }
            #[cfg(not(any(target_os = "linux", target_os = "android")))]
            {
                libc::lseek(fd, offset, libc::SEEK_HOLE)
            }
        };
        if pos >= 0 {
            return Ok(Some(pos));
        }
        let err = Error::last_os_error();
        if let Some(code) = err.raw_os_error() {
            if code == libc::ENXIO {
                return Ok(None);
            }
            if code == libc::EINVAL || code == libc::ENOTSUP || code == libc::EOPNOTSUPP {
                return Err(Error::from(ErrorKind::Unsupported));
            }
        }
        Err(err)
    }
    #[cfg(windows)]
    {
        let _ = (fd, offset);
        Err(Error::from(ErrorKind::Unsupported))
    }
}

/// Discards file data in `[offset, offset + length)` while keeping the logical size.
/// Returns `Ok(true)` if punched successfully.
/// Returns `Ok(false)` if filesystem does not support hole punching.
pub fn punch_hole(fd: RawFd, offset: i64, length: i64) -> Result<bool, Error> {
    if length <= 0 {
        return Ok(true);
    }
    // fallocate(PUNCH_HOLE) is Linux/Android-only; macOS and Windows report unsupported.
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let res = unsafe {
            libc::fallocate64(
                fd,
                libc::FALLOC_FL_PUNCH_HOLE | libc::FALLOC_FL_KEEP_SIZE,
                offset,
                length,
            )
        };
        if res == 0 {
            return Ok(true);
        }
        let err = Error::last_os_error();
        if let Some(code) = err.raw_os_error() {
            if code == libc::EOPNOTSUPP || code == libc::ENOTSUP || code == libc::EINVAL {
                return Ok(false);
            }
        }
        Err(err)
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (fd, offset);
        Ok(false)
    }
}

/// Returns the allocated/occupied disk bytes of the file.
pub fn file_occupied_bytes(file: &File) -> Result<i64, Error> {
    #[cfg(unix)]
    {
        use std::os::unix::io::AsRawFd;
        let fd = file.as_raw_fd();
        unsafe {
            #[cfg(any(target_os = "linux", target_os = "android"))]
            {
                let mut st: libc::stat64 = std::mem::zeroed();
                if libc::fstat64(fd, &mut st) != 0 {
                    return Err(Error::last_os_error());
                }
                Ok((st.st_blocks as i64) * 512)
            }
            #[cfg(not(any(target_os = "linux", target_os = "android")))]
            {
                let mut st: libc::stat = std::mem::zeroed();
                if libc::fstat(fd, &mut st) != 0 {
                    return Err(Error::last_os_error());
                }
                Ok((st.st_blocks as i64) * 512)
            }
        }
    }
    #[cfg(windows)]
    {
        Ok(file.metadata()?.len() as i64)
    }
}
