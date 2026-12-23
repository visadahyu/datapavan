// SPDX-License-Identifier: Apache-2.0
//! The TLS settings of a test: whom it trusts, how large its `ClientHello` is and whether it offers ECH.

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use rustls::client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier};
use rustls::client::{EchGreaseConfig, EchMode};
use rustls::crypto::aws_lc_rs::{self, hpke, kx_group};
use rustls::crypto::hpke::Hpke;
use rustls::crypto::{CryptoProvider, verify_tls12_signature, verify_tls13_signature};
use rustls::pki_types::{CertificateDer, ServerName, UnixTime};
use rustls::server::ParsedCertificate;
use rustls::{
    CertificateError, ClientConfig, DigitallySignedStruct, Error, RootCertStore, SignatureScheme,
};

/// Whom a test's TLS trusts.
#[derive(Clone, Debug)]
pub enum Trust {
    /// The project's own test server: this key (its `SubjectPublicKeyInfo`, DER), whatever name was asked for. The
    /// server never holds a certificate for a name that is not the project's, so the name is not compared.
    Key(Vec<u8>),
    /// Anyone else's server, the encrypted resolver's: these authorities, and the name.
    Authorities(Vec<CertificateDer<'static>>),
}

/// The key shares a `ClientHello` offers, which decide its size.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Shares {
    /// X25519 alone: the whole `ClientHello` fits one segment.
    Small,
    /// A post-quantum share first (X25519MLKEM768), as browsers send: more than one segment.
    Large,
}

/// The settings of one connection. `other_key` is set when a server shows a key that is not [`Trust::Key`]'s.
///
/// # Errors
/// When the library refuses the trust or the settings.
pub fn client_config(
    trust: &Trust,
    shares: Shares,
    ech_grease: bool,
    other_key: &Arc<AtomicBool>,
) -> Result<ClientConfig, Error> {
    let mut provider = aws_lc_rs::default_provider();
    provider.kx_groups = match shares {
        Shares::Small => vec![kx_group::X25519],
        Shares::Large => vec![kx_group::X25519MLKEM768, kx_group::X25519],
    };
    let provider = Arc::new(provider);
    let builder = ClientConfig::builder_with_provider(Arc::clone(&provider));
    let builder = if ech_grease {
        let suite = hpke::DH_KEM_X25519_HKDF_SHA256_AES_128;
        let (placeholder, _) = suite.generate_key_pair()?;
        builder.with_ech(EchMode::Grease(EchGreaseConfig::new(suite, placeholder)))?
    } else {
        builder.with_safe_default_protocol_versions()?
    };
    let mut config = match trust {
        Trust::Key(key) => builder
            .dangerous()
            .with_custom_certificate_verifier(Arc::new(OneKey {
                key: key.clone(),
                provider,
                other: Arc::clone(other_key),
            }))
            .with_no_client_auth(),
        Trust::Authorities(authorities) => {
            let mut roots = RootCertStore::empty();
            for authority in authorities {
                roots.add(authority.clone())?;
            }
            builder.with_root_certificates(roots).with_no_client_auth()
        }
    };
    // No session is taken up again: each try is a whole handshake.
    config.resumption = rustls::client::Resumption::disabled();
    Ok(config)
}

/// The key of a certificate, as [`Trust::Key`] wants it.
///
/// # Errors
/// When the bytes are not a certificate.
pub fn key_of(certificate: &CertificateDer<'_>) -> Result<Vec<u8>, Error> {
    Ok(ParsedCertificate::try_from(certificate)?
        .subject_public_key_info()
        .to_vec())
}

#[derive(Debug)]
struct OneKey {
    key: Vec<u8>,
    provider: Arc<CryptoProvider>,
    other: Arc<AtomicBool>,
}

impl ServerCertVerifier for OneKey {
    fn verify_server_cert(
        &self,
        end_entity: &CertificateDer<'_>,
        _: &[CertificateDer<'_>],
        _: &ServerName<'_>,
        _: &[u8],
        _: UnixTime,
    ) -> Result<ServerCertVerified, Error> {
        if key_of(end_entity)? == self.key {
            Ok(ServerCertVerified::assertion())
        } else {
            self.other.store(true, Ordering::Relaxed);
            Err(CertificateError::ApplicationVerificationFailure.into())
        }
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, Error> {
        verify_tls12_signature(
            message,
            cert,
            dss,
            &self.provider.signature_verification_algorithms,
        )
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, Error> {
        verify_tls13_signature(
            message,
            cert,
            dss,
            &self.provider.signature_verification_algorithms,
        )
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.provider
            .signature_verification_algorithms
            .supported_schemes()
    }
}
