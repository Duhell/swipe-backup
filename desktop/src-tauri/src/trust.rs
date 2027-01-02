use axum::http::{HeaderMap, StatusCode as Status};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    collections::VecDeque,
    fs, io,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};
use tempfile::NamedTempFile;

#[derive(Serialize, Deserialize)]
pub struct Identity {
    pub certificate: Vec<u8>,
    pub key: Vec<u8>,
}

fn save(path: &Path, value: &impl Serialize) -> io::Result<()> {
    // NamedTempFile is private on Unix. Persist only a complete file.
    let mut tmp = NamedTempFile::new_in(path.parent().unwrap())?;
    serde_json::to_writer(&mut tmp, value)?;
    tmp.as_file().sync_all()?;
    tmp.persist(path)?;
    Ok(())
}

impl Identity {
    pub fn load(dir: &Path) -> io::Result<Self> {
        let path = dir.join("tls.json");
        match fs::read(&path) {
            Ok(data) => Ok(serde_json::from_slice(&data)?),
            Err(e) if e.kind() == io::ErrorKind::NotFound => {
                let generated =
                    rcgen::generate_simple_self_signed(vec!["swipe-backup.local".into()])
                        .map_err(io::Error::other)?;
                let identity = Self {
                    certificate: generated.cert.der().to_vec(),
                    key: generated.signing_key.serialize_der(),
                };
                save(&path, &identity)?;
                Ok(identity)
            }
            Err(e) => Err(e),
        }
    }
}

pub fn fingerprint(cert: &[u8]) -> String {
    Sha256::digest(cert)[..8]
        .chunks(2)
        .map(|b| format!("{:02X}{:02X}", b[0], b[1]))
        .collect::<Vec<_>>()
        .join(" ")
}

#[derive(Clone, Serialize, Deserialize)]
pub struct Device {
    pub id: String,
    pub name: String,
    digest: String,
}

pub struct Trust {
    pub pin: String,
    pub devices: Vec<Device>,
    file: Option<PathBuf>,
    failures: VecDeque<Instant>,
}

fn pin() -> String {
    format!("{:06}", getrandom::u32().unwrap() % 1_000_000)
}

impl Default for Trust {
    fn default() -> Self {
        Self {
            pin: pin(),
            devices: vec![],
            file: None,
            failures: VecDeque::new(),
        }
    }
}

impl Trust {
    pub fn load(dir: &Path) -> io::Result<Self> {
        let file = dir.join("phones.json");
        let devices = match fs::read(&file) {
            Ok(data) => serde_json::from_slice(&data)?,
            Err(e) if e.kind() == io::ErrorKind::NotFound => vec![],
            Err(e) => return Err(e),
        };
        Ok(Self {
            devices,
            file: Some(file),
            ..Self::default()
        })
    }

    fn replace(&mut self, devices: Vec<Device>) -> io::Result<()> {
        if let Some(path) = &self.file {
            save(path, &devices)?;
        }
        self.devices = devices;
        Ok(())
    }

    pub fn revoke(&mut self, id: &str) -> io::Result<()> {
        let mut devices = self.devices.clone();
        devices.retain(|d| d.id != id);
        self.replace(devices)
    }

    pub fn authorized(&self, headers: &HeaderMap) -> bool {
        let Some(secret) = headers
            .get("authorization")
            .and_then(|s| s.to_str().ok()?.strip_prefix("Bearer "))
        else {
            return false;
        };
        if secret.len() != 64 {
            return false;
        }
        let hash = format!("{:x}", Sha256::digest(secret));
        self.devices.iter().any(|d| d.digest == hash)
    }

    pub fn enroll(&mut self, provided: &str, label: &str) -> Result<(String, String), Status> {
        self.failures
            .retain(|t| t.elapsed() < Duration::from_secs(60));
        if self.failures.len() >= 10 {
            return Err(Status::TOO_MANY_REQUESTS);
        }
        if self.pin != provided {
            self.failures.push_back(Instant::now());
            return Err(Status::UNAUTHORIZED);
        }
        let mut bytes = [0; 32];
        getrandom::fill(&mut bytes).map_err(|_| Status::INTERNAL_SERVER_ERROR)?;
        let secret = bytes.iter().map(|b| format!("{b:02x}")).collect::<String>();
        let digest = format!("{:x}", Sha256::digest(&secret));
        let id = digest[..12].to_owned();
        let name: String = label
            .chars()
            .filter(|c| c.is_alphanumeric() || " -_".contains(*c))
            .take(40)
            .collect();
        let name = if name.trim().is_empty() {
            "Android".into()
        } else {
            name
        };
        let mut devices = self.devices.clone();
        devices.push(Device {
            id: id.clone(),
            name,
            digest,
        });
        self.replace(devices)
            .map_err(|_| Status::INSUFFICIENT_STORAGE)?;
        while self.pin == provided {
            self.pin = pin();
        }
        self.failures.clear();
        Ok((secret, id))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn one_time_pin_persistence_and_revocation() {
        let dir = tempfile::tempdir().unwrap();
        let id = Identity::load(dir.path()).unwrap();
        assert_eq!(
            Identity::load(dir.path()).unwrap().certificate,
            id.certificate
        );
        let mut trust = Trust::load(dir.path()).unwrap();
        let old = trust.pin.clone();
        let (secret, phone) = trust.enroll(&old, "Phone").unwrap();
        assert_eq!(trust.enroll(&old, "Replay"), Err(Status::UNAUTHORIZED));
        let mut headers = HeaderMap::new();
        headers.insert("authorization", format!("Bearer {secret}").parse().unwrap());
        let mut trust = Trust::load(dir.path()).unwrap();
        assert!(trust.authorized(&headers));
        assert!(
            !fs::read_to_string(dir.path().join("phones.json"))
                .unwrap()
                .contains(&secret)
        );
        let pin = trust.pin.clone();
        let (second, _) = trust.enroll(&pin, "Second phone").unwrap();
        trust.revoke(&phone).unwrap();
        let reloaded = Trust::load(dir.path()).unwrap();
        assert!(!reloaded.authorized(&headers));
        headers.insert("authorization", format!("Bearer {second}").parse().unwrap());
        assert!(reloaded.authorized(&headers));
    }
}
